package de.papplic.ccr.gateway;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.portal.ServiceTokenGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ChatCompletionsControllerTest extends BaseIntegrationTest {

    @RegisterExtension
    static WireMockExtension anthropicMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @RegisterExtension
    static WireMockExtension openaiMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void providerUrls(DynamicPropertyRegistry registry) {
        registry.add("gateway.providers.base-urls.Anthropic", anthropicMock::baseUrl);
        registry.add("gateway.providers.base-urls.OpenAI", openaiMock::baseUrl);
        // Relaxed binding also exposes lower-case keys for lookup fallbacks in ProviderClient
        registry.add("gateway.providers.base-urls.anthropic", anthropicMock::baseUrl);
        registry.add("gateway.providers.base-urls.openai", openaiMock::baseUrl);
    }

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private AliasRegistryService aliases;

    @Autowired
    private LedgerWriter ledgerWriter;

    @Autowired
    private LlmRunEventBuffer eventBuffer;

    @Autowired
    private BudgetGuard budgetGuard;

    @Autowired
    private BudgetEventBuffer budgetEventBuffer;

    @BeforeEach
    void resetMocks() {
        anthropicMock.resetAll();
        openaiMock.resetAll();
        eventBuffer.clear();
        budgetEventBuffer.clear();
    }

    /** T7: provider slower than alias timeout → 502 {@code PROVIDER_ERROR}, no fallback. */
    @Test
    void providerTimeoutWithoutFallback_is502() {
        aliases.saveAlias(TestSeeds.TENANT_PAPPLIC, new ModelAlias(
                "flaky",
                de.papplic.ccr.models.DataClassification.INTERNAL,
                "gpt-4o",
                null,
                400));

        openaiMock.stubFor(post(urlEqualTo("/v1/chat/completions"))
                .willReturn(aResponse()
                        .withFixedDelay(2_000)
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"id":"too-late","object":"chat.completion","created":1,"model":"gpt-4o",
                                 "choices":[{"index":0,"message":{"role":"assistant","content":"late"},"finish_reason":"stop"}],
                                 "usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}
                                """)));

        webTestClient.mutate().responseTimeout(Duration.ofSeconds(5)).build()
                .post().uri("/llm/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .header(ChatCompletionsController.HEADER_DATA_CLASS, "intern")
                .bodyValue("""
                        {"model":"flaky","messages":[{"role":"user","content":"ping"}]}
                        """)
                .exchange()
                .expectStatus().isEqualTo(502)
                .expectBody()
                .jsonPath("$.error").isEqualTo(ProviderErrorException.CODE);

        openaiMock.verify(1, postRequestedFor(urlEqualTo("/v1/chat/completions")));
    }

    /** T7: primary times out, registry fallback succeeds → 200 and ledger {@code fallback_used}. */
    @Test
    void providerTimeoutWithFallback_usesFallbackAndMarksLedger() {
        String traceId = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa1";
        aliases.saveAlias(TestSeeds.TENANT_PAPPLIC, new ModelAlias(
                "resilient",
                de.papplic.ccr.models.DataClassification.INTERNAL,
                "claude-3-5-sonnet",
                "gpt-4o",
                400));

        anthropicMock.stubFor(post(urlEqualTo("/v1/chat/completions"))
                .willReturn(aResponse()
                        .withFixedDelay(2_000)
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"id":"primary-late","object":"chat.completion","created":1,"model":"claude-3-5-sonnet",
                                 "choices":[{"index":0,"message":{"role":"assistant","content":"late"},"finish_reason":"stop"}],
                                 "usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}
                                """)));
        openaiMock.stubFor(post(urlEqualTo("/v1/chat/completions"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"id":"fallback-ok","object":"chat.completion","created":2,"model":"gpt-4o",
                                 "choices":[{"index":0,"message":{"role":"assistant","content":"ok"},"finish_reason":"stop"}],
                                 "usage":{"prompt_tokens":4,"completion_tokens":2,"total_tokens":6}}
                                """)));

        webTestClient.mutate().responseTimeout(Duration.ofSeconds(5)).build()
                .post().uri("/llm/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .header(ChatCompletionsController.HEADER_DATA_CLASS, "intern")
                .header(ChatCompletionsController.HEADER_TRACE_ID, traceId)
                .bodyValue("""
                        {"model":"resilient","messages":[{"role":"user","content":"ping"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.model").isEqualTo("gpt-4o")
                .jsonPath("$.choices[0].message.content").isEqualTo("ok");

        anthropicMock.verify(1, postRequestedFor(urlEqualTo("/v1/chat/completions")));
        openaiMock.verify(1, postRequestedFor(urlEqualTo("/v1/chat/completions")));

        GatewayLedgerRecord row = awaitLedgerRow(traceId);
        assertThat(row.alias()).isEqualTo("resilient");
        assertThat(row.modelId()).isEqualTo("gpt-4o");
        assertThat(row.fallbackUsed()).isTrue();
        assertThat(row.status()).isEqualTo("OK");
    }

    @Test
    void personalDataToDisallowedProviderIs403() {
        aliases.saveAlias(TestSeeds.TENANT_PAPPLIC, new ModelAlias(
                "leaky",
                de.papplic.ccr.models.DataClassification.RESTRICTED,
                "claude-3-5-sonnet",
                null,
                30_000));

        anthropicMock.stubFor(post(urlEqualTo("/v1/chat/completions"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"id":"should-not-be-called","object":"chat.completion","created":1,"model":"claude-3-5-sonnet",
                                 "choices":[{"index":0,"message":{"role":"assistant","content":"nope"},"finish_reason":"stop"}],
                                 "usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}
                                """)));

        webTestClient.post().uri("/llm/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .header(ChatCompletionsController.HEADER_DATA_CLASS, "personenbezogen")
                .bodyValue("""
                        {"model":"leaky","messages":[{"role":"user","content":"secret PII"}]}
                        """)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.error").isEqualTo(DataClassNotAllowedException.CODE);

        anthropicMock.verify(0, postRequestedFor(urlEqualTo("/v1/chat/completions")));
    }

    @Test
    void standardInternal_forwardsToOpenAiCompatibleProvider() {
        openaiMock.stubFor(post(urlEqualTo("/v1/chat/completions"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"id":"chatcmpl-1","object":"chat.completion","created":1710000000,"model":"gpt-4o",
                                 "choices":[{"index":0,"message":{"role":"assistant","content":"hello"},"finish_reason":"stop"}],
                                 "usage":{"prompt_tokens":3,"completion_tokens":1,"total_tokens":4}}
                                """)));

        webTestClient.post().uri("/llm/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .header(ChatCompletionsController.HEADER_DATA_CLASS, "intern")
                .bodyValue("""
                        {"model":"standard","messages":[{"role":"user","content":"hi"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.model").isEqualTo("gpt-4o")
                .jsonPath("$.choices[0].message.content").isEqualTo("hello");

        openaiMock.verify(1, postRequestedFor(urlEqualTo("/v1/chat/completions")));
    }

    @Test
    void stream_returnsSseChunksInOrder() {
        String sseBody = """
                data: {"id":"chatcmpl-s","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"role":"assistant","content":"Hel"}}]}

                data: {"id":"chatcmpl-s","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"content":"lo"}}]}

                data: [DONE]

                """;
        openaiMock.stubFor(post(urlEqualTo("/v1/chat/completions"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream")
                        .withBody(sseBody)));

        webTestClient.post().uri("/llm/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .header(ChatCompletionsController.HEADER_DATA_CLASS, "intern")
                .bodyValue("""
                        {"model":"standard","stream":true,"messages":[{"role":"user","content":"hi"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM)
                .expectBodyList(String.class)
                .value(chunks -> {
                    String joined = String.join("", chunks);
                    int hel = joined.indexOf("Hel");
                    int lo = joined.indexOf("lo");
                    int done = joined.indexOf("[DONE]");
                    org.assertj.core.api.Assertions.assertThat(hel).isGreaterThanOrEqualTo(0);
                    org.assertj.core.api.Assertions.assertThat(lo).isGreaterThan(hel);
                    org.assertj.core.api.Assertions.assertThat(done).isGreaterThan(lo);
                });

        openaiMock.verify(1, postRequestedFor(urlEqualTo("/v1/chat/completions")));
    }

    @Test
    void toolCallResponse_hasOpenAiStructure() {
        openaiMock.stubFor(post(urlEqualTo("/v1/chat/completions"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"id":"chatcmpl-tool","object":"chat.completion","created":1710000001,"model":"gpt-4o",
                                 "choices":[{"index":0,"message":{"role":"assistant","content":null,
                                   "tool_calls":[{"id":"call_1","type":"function",
                                     "function":{"name":"lookup","arguments":"{\\"q\\":\\"x\\"}"}}]},
                                   "finish_reason":"tool_calls"}],
                                 "usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}}
                                """)));

        webTestClient.post().uri("/llm/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .header(ChatCompletionsController.HEADER_DATA_CLASS, "intern")
                .bodyValue("""
                        {"model":"standard","messages":[{"role":"user","content":"lookup x"}],
                         "tools":[{"type":"function","function":{"name":"lookup","description":"d","parameters":{"type":"object"}}}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.choices[0].finish_reason").isEqualTo("tool_calls")
                .jsonPath("$.choices[0].message.tool_calls[0].id").isEqualTo("call_1")
                .jsonPath("$.choices[0].message.tool_calls[0].type").isEqualTo("function")
                .jsonPath("$.choices[0].message.tool_calls[0].function.name").isEqualTo("lookup")
                .jsonPath("$.choices[0].message.tool_calls[0].function.arguments").isEqualTo("{\"q\":\"x\"}");

        openaiMock.verify(1, postRequestedFor(urlEqualTo("/v1/chat/completions")));
    }

    /** AK-3: exhausted project budget → 429 before any provider call. */
    @Test
    void exhaustedBudgetIs429() {
        budgetGuard.upsert(
                TestSeeds.TENANT_PAPPLIC,
                TestSeeds.PROJECT_DEMO_SHOP,
                BudgetGuard.currentYearMonth(),
                new BigDecimal("10.0000"),
                new BigDecimal("10.0000"));

        openaiMock.stubFor(post(urlEqualTo("/v1/chat/completions"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"id":"should-not-run","object":"chat.completion","created":1,"model":"gpt-4o",
                                 "choices":[{"index":0,"message":{"role":"assistant","content":"x"},"finish_reason":"stop"}],
                                 "usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}
                                """)));

        webTestClient.post().uri("/llm/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .header(ChatCompletionsController.HEADER_PROJECT, TestSeeds.PROJECT_DEMO_SHOP.toString())
                .header(ChatCompletionsController.HEADER_DATA_CLASS, "intern")
                .bodyValue("""
                        {"model":"standard","messages":[{"role":"user","content":"hi"}]}
                        """)
                .exchange()
                .expectStatus().isEqualTo(429)
                .expectBody()
                .jsonPath("$.error").isEqualTo(BudgetExceededException.CODE);

        openaiMock.verify(0, postRequestedFor(urlEqualTo("/v1/chat/completions")));
    }

    /**
     * AK-1: SpecLab-style call with alias {@code gruendlich} produces exactly one ledger row
     * with service {@code speclab}, resolved model, cost &gt; 0, matching trace_id, and no plaintext.
     */
    @Test
    void gruendlichFromSpeclab_writesLedgerAndLlmRunWithoutPlaintext() {
        String traceId = "4bf92f3577b34da6a3ce929d0e0e4736";
        String prompt = "Generate a factory-spec for the checkout flow with PII fields";
        anthropicMock.stubFor(post(urlEqualTo("/v1/chat/completions"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"id":"chatcmpl-ak1","object":"chat.completion","created":1710000100,"model":"claude-3-5-sonnet",
                                 "choices":[{"index":0,"message":{"role":"assistant","content":"spec draft"},"finish_reason":"stop"}],
                                 "usage":{"prompt_tokens":120,"completion_tokens":80,"total_tokens":200}}
                                """)));

        webTestClient.post().uri("/llm/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .header(ChatCompletionsController.HEADER_DATA_CLASS, "intern")
                .header(ChatCompletionsController.HEADER_SOURCE, "speclab")
                .header(ChatCompletionsController.HEADER_SPEC_REF, "demo-checkout")
                .header(ChatCompletionsController.HEADER_TASK_REF, "T-42")
                .header(ChatCompletionsController.HEADER_TRACEPARENT,
                        "00-" + traceId + "-00f067aa0ba902b7-01")
                .bodyValue("""
                        {"model":"gruendlich","messages":[{"role":"user","content":"%s"}]}
                        """.formatted(prompt))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.model").isEqualTo("claude-3-5-sonnet");

        anthropicMock.verify(1, postRequestedFor(urlEqualTo("/v1/chat/completions")));

        GatewayLedgerRecord row = awaitLedgerRow(traceId);
        assertThat(row.sourceSystem()).isEqualTo("speclab");
        assertThat(row.alias()).isEqualTo("gruendlich");
        assertThat(row.modelId()).isEqualTo("claude-3-5-sonnet");
        assertThat(row.dataClassification()).isEqualTo("INTERNAL");
        assertThat(row.traceId()).isEqualTo(traceId);
        assertThat(row.specRef()).isEqualTo("demo-checkout");
        assertThat(row.taskRef()).isEqualTo("T-42");
        assertThat(row.promptSha256()).matches("^[a-f0-9]{64}$");
        assertThat(row.promptSha256()).doesNotContain("PII");
        assertThat(row.promptSha256()).doesNotContain("checkout");
        assertThat(row.fallbackUsed()).isFalse();
        assertThat(row.promptTokens()).isEqualTo(120);
        assertThat(row.completionTokens()).isEqualTo(80);
        assertThat(row.costEur()).isGreaterThan(BigDecimal.ZERO);
        assertThat(row.status()).isEqualTo("OK");
        assertThat(row.durationMs()).isNotNull().isGreaterThanOrEqualTo(0);

        LlmRunEvent event = awaitLlmRunEvent(traceId);
        assertThat(event.eventType()).isEqualTo("llm.run");
        assertThat(event.traceId()).isEqualTo(traceId);
        assertThat(event.payload()).containsEntry("source_system", "speclab")
                .containsEntry("alias", "gruendlich")
                .containsEntry("model_id", "claude-3-5-sonnet")
                .doesNotContainKeys("prompt", "response", "messages", "content");
        assertThat(event.asEnvelope().toString()).doesNotContain(prompt);
        assertThat(event.asEnvelope().toString()).doesNotContain("spec draft");
    }

    private GatewayLedgerRecord awaitLedgerRow(String traceId) {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            List<GatewayLedgerRecord> rows = ledgerWriter.findRecent(TestSeeds.TENANT_PAPPLIC, 20);
            for (GatewayLedgerRecord row : rows) {
                if (traceId.equals(row.traceId())) {
                    return row;
                }
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new AssertionError("No ledger row for trace_id=" + traceId);
    }

    private LlmRunEvent awaitLlmRunEvent(String traceId) {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            for (LlmRunEvent event : eventBuffer.snapshot()) {
                if (traceId.equals(event.traceId())) {
                    return event;
                }
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new AssertionError("No llm.run event for trace_id=" + traceId);
    }
}


