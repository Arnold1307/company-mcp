package de.papplic.ccr.gateway;

import de.papplic.ccr.models.ApprovedModel;
import de.papplic.ccr.models.DataClassification;
import org.junit.jupiter.api.Test;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class ProviderClientSseParseTest {

    private static final ApprovedModel MODEL = new ApprovedModel(
            "model", "Model", "local", DataClassification.RESTRICTED, "LOCAL", "", true);
    private static final OpenAiChatRequest REQUEST = new OpenAiChatRequest(
            "standard", List.of(new OpenAiChatMessage("user", "hello", null, null, null)),
            null, null, true, null, null);

    @Test
    void emitsCompleteEventBeforeProviderClosesConnection() throws Exception {
        BlockingQueue<byte[]> queue = new LinkedBlockingQueue<>();
        queue.put("data: first\n\n".getBytes(StandardCharsets.UTF_8));
        AtomicBoolean closed = new AtomicBoolean(false);
        AtomicBoolean cancelled = new AtomicBoolean(false);

        ProviderClient.SseStream stream = new ProviderClient.SseStream() {
            @Override
            public byte[] nextChunk() throws InterruptedException {
                return queue.poll(2, TimeUnit.SECONDS);
            }

            @Override
            public void close() {
                closed.set(true);
            }
        };

        List<String> events = new ArrayList<>();
        client(stream).streamChatCompletions(MODEL, REQUEST, 10000, payload -> {
            events.add(payload);
            cancelled.set(true);
        }, cancelled::get);

        assertThat(events).containsExactly("first");
        assertThat(closed.get()).isTrue();
    }

    @Test
    void preservesUtf8AcrossTransportBufferBoundaries() {
        byte[] wire = "data: {\"content\":\"Grüße 🌍\"}\n\ndata: [DONE]\n\n"
                .getBytes(StandardCharsets.UTF_8);
        int split = 0;
        while ((wire[split] & 0xff) != 0xc3) {
            split++;
        }
        List<String> events = new ArrayList<>();
        client(chunks(
                Arrays.copyOfRange(wire, 0, split + 1),
                Arrays.copyOfRange(wire, split + 1, wire.length)))
                .streamChatCompletions(MODEL, REQUEST, 10000, events::add, () -> false);
        assertThat(events).containsExactly("{\"content\":\"Grüße 🌍\"}", "[DONE]");
    }

    @Test
    void joinsMultilineDataAndIgnoresHeartbeatWithoutStrippingPayload() {
        List<String> events = new ArrayList<>();
        client(chunks(
                ": heartbeat\r\n\r\nevent: message\r\ndata: first  \r\ndata: second\r\n\r\ndata: [DONE]\r\n\r\n"
                        .getBytes(StandardCharsets.UTF_8)))
                .streamChatCompletions(MODEL, REQUEST, 10000, events::add, () -> false);
        assertThat(events).containsExactly("first  \nsecond", "[DONE]");
    }

    @Test
    void doneTerminatesAndCancelsProviderThatKeepsConnectionOpen() throws Exception {
        BlockingQueue<byte[]> queue = new LinkedBlockingQueue<>();
        queue.put("data: first\n\ndata: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
        AtomicBoolean closed = new AtomicBoolean(false);

        ProviderClient.SseStream stream = new ProviderClient.SseStream() {
            @Override
            public byte[] nextChunk() throws InterruptedException {
                return queue.poll(2, TimeUnit.SECONDS);
            }

            @Override
            public void close() {
                closed.set(true);
            }
        };

        List<String> events = new ArrayList<>();
        client(stream).streamChatCompletions(MODEL, REQUEST, 10000, events::add, () -> false);

        assertThat(events).containsExactly("first", "[DONE]");
        assertThat(closed.get()).isTrue();
    }

    private static ProviderClient client(ProviderClient.SseStream stream) {
        GatewayProviderProperties properties = new GatewayProviderProperties();
        properties.setBaseUrls(Map.of("local", "http://provider.invalid"));
        return new ProviderClient(HttpClient.newHttpClient(), (url, body, timeoutMs) -> stream, properties);
    }

    private static ProviderClient.SseStream chunks(byte[]... chunks) {
        return new ProviderClient.SseStream() {
            private int idx = 0;

            @Override
            public byte[] nextChunk() {
                return idx < chunks.length ? chunks[idx++] : null;
            }

            @Override
            public void close() {
            }
        };
    }
}
