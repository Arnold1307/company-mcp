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

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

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

    @BeforeEach
    void resetMocks() {
        anthropicMock.resetAll();
        openaiMock.resetAll();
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
}

