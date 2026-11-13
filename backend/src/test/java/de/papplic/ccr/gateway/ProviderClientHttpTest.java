package de.papplic.ccr.gateway;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import de.papplic.ccr.models.ApprovedModel;
import de.papplic.ccr.models.DataClassification;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

class ProviderClientHttpTest {
    @RegisterExtension
    static WireMockExtension provider = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort()).build();

    @Test
    void streamingRequestsUsageFromOpenAiProvider() {
        provider.stubFor(post(urlEqualTo("/v1/chat/completions"))
                .willReturn(ok().withHeader("Content-Type", "text/event-stream")
                        .withBody("data: {\"choices\":[]}\n\ndata: [DONE]\n\n")));
        GatewayProviderProperties properties = new GatewayProviderProperties();
        properties.setBaseUrls(Map.of("local", provider.baseUrl()));
        ProviderClient client = new ProviderClient(WebClient.builder(), properties);
        ApprovedModel model = new ApprovedModel("approved", "Approved", "local", DataClassification.RESTRICTED,
                "LOCAL", "", true);
        OpenAiChatRequest request = new OpenAiChatRequest("standard",
                List.of(new OpenAiChatMessage("user", "hello", null, null, null)), null, null, true, null, null);

        StepVerifier.create(client.streamChatCompletions(model, request, 10000))
                .expectNext("{\"choices\":[]}", "[DONE]").verifyComplete();

        provider.verify(postRequestedFor(urlEqualTo("/v1/chat/completions"))
                .withRequestBody(matchingJsonPath("$.model", equalTo("approved")))
                .withRequestBody(matchingJsonPath("$.stream_options.include_usage", equalTo("true"))));
    }
}
