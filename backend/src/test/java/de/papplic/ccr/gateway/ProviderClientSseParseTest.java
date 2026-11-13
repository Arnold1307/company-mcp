package de.papplic.ccr.gateway;

import de.papplic.ccr.models.ApprovedModel;
import de.papplic.ccr.models.DataClassification;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import reactor.test.publisher.TestPublisher;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

class ProviderClientSseParseTest {

    private static final ApprovedModel MODEL = new ApprovedModel(
            "model", "Model", "local", DataClassification.RESTRICTED, "LOCAL", "", true);
    private static final OpenAiChatRequest REQUEST = new OpenAiChatRequest(
            "standard", List.of(new OpenAiChatMessage("user", "hello", null, null, null)),
            null, null, true, null, null);

    @Test
    void emitsCompleteEventBeforeProviderClosesConnection() {
        TestPublisher<DataBuffer> response = TestPublisher.create();
        StepVerifier.create(client(response.flux()).streamChatCompletions(MODEL, REQUEST, 10000))
                .then(() -> response.next(bytes("data: first\n\n")))
                .expectNext("first")
                .thenCancel()
                .verify(Duration.ofSeconds(2));
        response.assertCancelled();
    }

    @Test
    void preservesUtf8AcrossTransportBufferBoundaries() {
        byte[] wire = "data: {\"content\":\"Grüße 🌍\"}\n\ndata: [DONE]\n\n"
                .getBytes(StandardCharsets.UTF_8);
        int split = 0;
        while ((wire[split] & 0xff) != 0xc3) {
            split++;
        }
        Flux<DataBuffer> response = Flux.just(
                DefaultDataBufferFactory.sharedInstance.wrap(Arrays.copyOfRange(wire, 0, split + 1)),
                DefaultDataBufferFactory.sharedInstance.wrap(Arrays.copyOfRange(wire, split + 1, wire.length)));
        StepVerifier.create(client(response).streamChatCompletions(MODEL, REQUEST, 10000))
                .expectNext("{\"content\":\"Grüße 🌍\"}", "[DONE]")
                .verifyComplete();
    }

    @Test
    void joinsMultilineDataAndIgnoresHeartbeatWithoutStrippingPayload() {
        Flux<DataBuffer> response = Flux.just(bytes(
                ": heartbeat\r\n\r\nevent: message\r\ndata: first  \r\ndata: second\r\n\r\ndata: [DONE]\r\n\r\n"));
        StepVerifier.create(client(response).streamChatCompletions(MODEL, REQUEST, 10000))
                .expectNext("first  \nsecond", "[DONE]")
                .verifyComplete();
    }

    @Test
    void doneTerminatesAndCancelsProviderThatKeepsConnectionOpen() {
        TestPublisher<DataBuffer> response = TestPublisher.create();
        StepVerifier.create(client(response.flux()).streamChatCompletions(MODEL, REQUEST, 10000))
                .then(() -> response.next(bytes("data: first\n\ndata: [DONE]\n\n")))
                .expectNext("first", "[DONE]")
                .expectComplete()
                .verify(Duration.ofSeconds(2));
        response.assertCancelled();
    }

    private static ProviderClient client(Flux<DataBuffer> response) {
        GatewayProviderProperties properties = new GatewayProviderProperties();
        properties.setBaseUrls(Map.of("local", "http://provider.invalid"));
        WebClient.Builder builder = WebClient.builder().exchangeFunction(request -> Mono.just(
                ClientResponse.create(HttpStatus.OK)
                        .header("Content-Type", MediaType.TEXT_EVENT_STREAM_VALUE)
                        .body(response)
                        .build()));
        return new ProviderClient(builder, properties);
    }

    private static DataBuffer bytes(String value) {
        return DefaultDataBufferFactory.sharedInstance.wrap(value.getBytes(StandardCharsets.UTF_8));
    }
}
