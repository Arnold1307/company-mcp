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
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayEndpointsTest extends BaseIntegrationTest {

    @RegisterExtension
    static WireMockExtension openaiMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void providerUrls(DynamicPropertyRegistry registry) {
        registry.add("gateway.providers.base-urls.OpenAI", openaiMock::baseUrl);
        registry.add("gateway.providers.base-urls.openai", openaiMock::baseUrl);
    }

    @Autowired
    private WebTestClient webTestClient;

    @BeforeEach
    void resetMocks() {
        openaiMock.resetAll();
    }

    @Test
    void testAlias_chatCompletions_returnsFileWithoutProviderCall() {
        webTestClient.post().uri("/llm/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .header(ChatCompletionsController.HEADER_DATA_CLASS, "intern")
                .bodyValue("""
                        {"model":"test","messages":[{"role":"user","content":"hello"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.choices[0].message.content").isEqualTo("TEST_RESPONSE")
                .jsonPath("$.model").isEqualTo("test");

        openaiMock.verify(0, postRequestedFor(urlEqualTo("/v1/chat/completions")));
    }

    @Test
    void embeddings_forwardsToProvider() {
        openaiMock.stubFor(post(urlEqualTo("/v1/embeddings"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"object":"list","data":[{"object":"embedding","index":0,"embedding":[0.1,0.2]}],
                                 "model":"gpt-4o","usage":{"prompt_tokens":2,"total_tokens":2}}
                                """)));

        webTestClient.post().uri("/llm/v1/embeddings")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .header(ChatCompletionsController.HEADER_DATA_CLASS, "intern")
                .bodyValue("""
                        {"model":"embedding","input":"hello world"}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data[0].embedding[0]").isEqualTo(0.1)
                .jsonPath("$.model").isEqualTo("gpt-4o");

        openaiMock.verify(1, postRequestedFor(urlEqualTo("/v1/embeddings")));
    }

    @Test
    void testAlias_embeddings_returnsFileWithoutProviderCall() {
        webTestClient.post().uri("/llm/v1/embeddings")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .header(ChatCompletionsController.HEADER_DATA_CLASS, "intern")
                .bodyValue("""
                        {"model":"test","input":"ignored"}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.data[0].embedding[0]").isEqualTo(0.01)
                .jsonPath("$.model").isEqualTo("test");

        openaiMock.verify(0, postRequestedFor(urlEqualTo("/v1/embeddings")));
    }

    @Test
    void models_listsAliases() {
        webTestClient.get().uri("/llm/v1/models")
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.object").isEqualTo("list")
                .jsonPath("$.data[?(@.id == 'standard')]").exists()
                .jsonPath("$.data[?(@.id == 'test')]").exists()
                .jsonPath("$.data[?(@.id == 'embedding')]").exists()
                .jsonPath("$.data[?(@.id == 'gruendlich')]").exists();
    }

    @Test
    void messages_anthropicShape_viaOpenAiProvider() {
        openaiMock.stubFor(post(urlEqualTo("/v1/chat/completions"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"id":"chatcmpl-msg","object":"chat.completion","created":1,"model":"gpt-4o",
                                 "choices":[{"index":0,"message":{"role":"assistant","content":"hi there"},"finish_reason":"stop"}],
                                 "usage":{"prompt_tokens":3,"completion_tokens":2,"total_tokens":5}}
                                """)));

        webTestClient.post().uri("/llm/v1/messages")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .header(ChatCompletionsController.HEADER_DATA_CLASS, "intern")
                .bodyValue("""
                        {"model":"standard","max_tokens":64,"messages":[{"role":"user","content":"hi"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.type").isEqualTo("message")
                .jsonPath("$.role").isEqualTo("assistant")
                .jsonPath("$.content[0].type").isEqualTo("text")
                .jsonPath("$.content[0].text").isEqualTo("hi there")
                .jsonPath("$.usage.input_tokens").isEqualTo(3)
                .jsonPath("$.usage.output_tokens").isEqualTo(2);

        openaiMock.verify(1, postRequestedFor(urlEqualTo("/v1/chat/completions")));
    }

    @Test
    void testAlias_messages_returnsFileWithoutProviderCall() {
        webTestClient.post().uri("/llm/v1/messages")
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .header(ChatCompletionsController.HEADER_DATA_CLASS, "intern")
                .bodyValue("""
                        {"model":"test","max_tokens":16,"messages":[{"role":"user","content":"x"}]}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.type").isEqualTo("message")
                .jsonPath("$.content[0].text").isEqualTo("TEST_RESPONSE")
                .jsonPath("$.model").isEqualTo("test");

        openaiMock.verify(0, postRequestedFor(urlEqualTo("/v1/chat/completions")));
        assertThat(TestResponseCatalog.isTestAlias("TEST")).isTrue();
    }
}
