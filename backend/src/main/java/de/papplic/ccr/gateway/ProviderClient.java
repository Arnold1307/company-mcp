package de.papplic.ccr.gateway;

import de.papplic.ccr.models.ApprovedModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Forwards OpenAI-compatible chat and embedding requests to a provider base URL
 * using Java's {@link HttpClient} on virtual threads.
 * Base URLs are configured per provider name (tests point them at WireMock).
 */
@Component
public class ProviderClient {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int STREAM_BUFFER_BYTES = 8192;

    /**
     * Abstraction over streaming HTTP transport so SSE parsing and cancellation
     * can be unit-tested without starting a socket server.
     */
    @FunctionalInterface
    public interface StreamingTransport {
        SseStream openSseStream(String url, Map<String, Object> body, int timeoutMs) throws Exception;
    }

    public interface SseStream extends AutoCloseable {
        /**
         * Returns the next chunk of raw wire bytes, or {@code null} on EOF.
         */
        byte[] nextChunk() throws Exception;

        @Override
        void close();
    }

    private final HttpClient httpClient;
    private final StreamingTransport streamingTransport;
    private final Map<String, String> providerBaseUrls;

    @Autowired
    public ProviderClient(HttpClient httpClient, GatewayProviderProperties properties) {
        this(httpClient, defaultStreamingTransport(httpClient), properties);
    }

    ProviderClient(HttpClient httpClient, StreamingTransport streamingTransport, GatewayProviderProperties properties) {
        this.httpClient = httpClient;
        this.streamingTransport = streamingTransport;
        this.providerBaseUrls = properties.getBaseUrls() != null ? properties.getBaseUrls() : Map.of();
    }

    public OpenAiChatResponse chatCompletions(ApprovedModel model, OpenAiChatRequest request, int timeoutMs) {
        String baseUrl = requireBaseUrl(model.provider());
        Map<String, Object> upstream = buildUpstreamBody(model, request, false);

        try {
            String requestBody = JSON.writeValueAsString(upstream);
            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(URI.create(trimSlash(baseUrl) + "/v1/chat/completions"))
                    .timeout(Duration.ofMillis(Math.max(timeoutMs, 1)))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> httpResponse = httpClient.send(
                    httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (httpResponse.statusCode() >= 400) {
                throw new ProviderErrorException(
                        "Provider '" + model.provider() + "' returned HTTP " + httpResponse.statusCode());
            }
            String raw = httpResponse.body();
            if (raw == null || raw.isBlank()) {
                throw new ProviderErrorException("Empty response from provider '" + model.provider() + "'.");
            }
            OpenAiChatResponse response = JSON.readValue(raw, OpenAiChatResponse.class);
            if (response == null) {
                throw new ProviderErrorException("Empty response from provider '" + model.provider() + "'.");
            }
            return new OpenAiChatResponse(
                    response.id(),
                    response.object(),
                    response.created(),
                    model.modelId(),
                    response.choices(),
                    response.usage()
            );
        } catch (ProviderErrorException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderErrorException("Provider '" + model.provider() + "' call interrupted", e);
        } catch (Exception e) {
            throw new ProviderErrorException("Provider '" + model.provider() + "' call failed: " + e.getMessage(), e);
        }
    }

    /**
     * Streams provider SSE as ordered data payloads (the JSON after {@code data:}, or {@code [DONE]}).
     * Stops immediately on {@code [DONE]} or when {@code isCancelled} becomes true, closing the underlying stream.
     */
    public void streamChatCompletions(
            ApprovedModel model,
            OpenAiChatRequest request,
            int timeoutMs,
            Consumer<String> onEvent,
            BooleanSupplier isCancelled) {
        String baseUrl = requireBaseUrl(model.provider());
        Map<String, Object> upstream = buildUpstreamBody(model, request, true);
        String url = trimSlash(baseUrl) + "/v1/chat/completions";

        try (SseStream stream = streamingTransport.openSseStream(url, upstream, timeoutMs)) {
            SseDecoder decoder = new SseDecoder(onEvent, isCancelled);
            byte[] chunk;
            while (!isCancelled.getAsBoolean() && !decoder.isDone() && (chunk = stream.nextChunk()) != null) {
                if (chunk.length > 0) {
                    decoder.feed(chunk);
                }
            }
            if (!isCancelled.getAsBoolean() && !decoder.isDone()) {
                decoder.finish();
            }
        } catch (ProviderErrorException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderErrorException("Provider '" + model.provider() + "' stream interrupted", e);
        } catch (Exception e) {
            throw new ProviderErrorException(
                    "Provider '" + model.provider() + "' stream failed: " + e.getMessage(), e);
        }
    }

    public OpenAiEmbeddingResponse embeddings(ApprovedModel model, OpenAiEmbeddingRequest request, int timeoutMs) {
        String baseUrl = requireBaseUrl(model.provider());
        Map<String, Object> upstream = new HashMap<>();
        upstream.put("model", model.modelId());
        upstream.put("input", request.input());

        try {
            String requestBody = JSON.writeValueAsString(upstream);
            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(URI.create(trimSlash(baseUrl) + "/v1/embeddings"))
                    .timeout(Duration.ofMillis(Math.max(timeoutMs, 1)))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> httpResponse = httpClient.send(
                    httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (httpResponse.statusCode() >= 400) {
                throw new ProviderErrorException(
                        "Provider '" + model.provider() + "' returned HTTP " + httpResponse.statusCode());
            }
            String raw = httpResponse.body();
            if (raw == null || raw.isBlank()) {
                throw new ProviderErrorException("Empty embeddings response from provider '" + model.provider() + "'.");
            }
            OpenAiEmbeddingResponse response = JSON.readValue(raw, OpenAiEmbeddingResponse.class);
            if (response == null) {
                throw new ProviderErrorException("Empty embeddings response from provider '" + model.provider() + "'.");
            }
            return new OpenAiEmbeddingResponse(
                    response.object(),
                    response.data(),
                    model.modelId(),
                    response.usage());
        } catch (ProviderErrorException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderErrorException("Provider '" + model.provider() + "' embeddings call interrupted", e);
        } catch (Exception e) {
            throw new ProviderErrorException(
                    "Provider '" + model.provider() + "' embeddings call failed: " + e.getMessage(), e);
        }
    }

    private static StreamingTransport defaultStreamingTransport(HttpClient httpClient) {
        return (url, body, timeoutMs) -> {
            String requestBody = JSON.writeValueAsString(body);
            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofMillis(Math.max(timeoutMs, 1)))
                    .header("Content-Type", "application/json")
                    .header("Accept", "text/event-stream, application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<InputStream> response;
            try {
                response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofInputStream());
            } catch (HttpTimeoutException e) {
                throw new ProviderErrorException("Provider stream timed out", e);
            }
            if (response.statusCode() >= 400) {
                try (InputStream errStream = response.body()) {
                    // Drain/close error body so connection can be recycled/closed cleanly.
                } catch (IOException ignored) {
                }
                throw new ProviderErrorException("Provider returned HTTP " + response.statusCode());
            }
            InputStream inputStream = response.body();
            byte[] buffer = new byte[STREAM_BUFFER_BYTES];
            return new SseStream() {
                @Override
                public byte[] nextChunk() throws IOException {
                    int read = inputStream.read(buffer);
                    if (read < 0) {
                        return null;
                    }
                    byte[] out = new byte[read];
                    System.arraycopy(buffer, 0, out, 0, read);
                    return out;
                }

                @Override
                public void close() {
                    try {
                        inputStream.close();
                    } catch (IOException ignored) {
                    }
                }
            };
        };
    }

    /**
     * Stateful incremental UTF-8 + SSE event decoder preserving multi-byte sequences across chunk boundaries.
     */
    private static final class SseDecoder {
        private final Consumer<String> onEvent;
        private final BooleanSupplier isCancelled;
        private final CharsetDecoder utf8 = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE);
        private byte[] pendingBytes = new byte[0];
        private final StringBuilder line = new StringBuilder();
        private final StringBuilder data = new StringBuilder();
        private boolean hasData;
        private boolean lastWasCr;
        private boolean done;

        private SseDecoder(Consumer<String> onEvent, BooleanSupplier isCancelled) {
            this.onEvent = onEvent;
            this.isCancelled = isCancelled;
        }

        boolean isDone() {
            return done;
        }

        void feed(byte[] chunk) {
            ByteBuffer in = combinePending(chunk);
            CharBuffer out = CharBuffer.allocate(chunk.length + 4);
            utf8.decode(in, out, false);
            out.flip();
            saveRemaining(in);
            processChars(out);
        }

        void finish() {
            ByteBuffer in = ByteBuffer.wrap(pendingBytes);
            CharBuffer out = CharBuffer.allocate(pendingBytes.length + 4);
            utf8.decode(in, out, true);
            utf8.flush(out);
            out.flip();
            pendingBytes = new byte[0];
            processChars(out);
            if (!done && !isCancelled.getAsBoolean()) {
                if (!line.isEmpty()) {
                    handleLine(line.toString());
                    line.setLength(0);
                }
                dispatchEventIfPresent();
            }
        }

        private ByteBuffer combinePending(byte[] chunk) {
            if (pendingBytes.length == 0) {
                return ByteBuffer.wrap(chunk);
            }
            byte[] combined = new byte[pendingBytes.length + chunk.length];
            System.arraycopy(pendingBytes, 0, combined, 0, pendingBytes.length);
            System.arraycopy(chunk, 0, combined, pendingBytes.length, chunk.length);
            pendingBytes = new byte[0];
            return ByteBuffer.wrap(combined);
        }

        private void saveRemaining(ByteBuffer in) {
            int rem = in.remaining();
            if (rem > 0) {
                pendingBytes = new byte[rem];
                in.get(pendingBytes);
            }
        }

        private void processChars(CharBuffer chars) {
            while (chars.hasRemaining() && !done && !isCancelled.getAsBoolean()) {
                char c = chars.get();
                if (c == '\n') {
                    if (lastWasCr) {
                        lastWasCr = false;
                        continue;
                    }
                    handleLine(line.toString());
                    line.setLength(0);
                } else if (c == '\r') {
                    lastWasCr = true;
                    handleLine(line.toString());
                    line.setLength(0);
                } else {
                    lastWasCr = false;
                    line.append(c);
                }
            }
        }

        private void handleLine(String rawLine) {
            if (rawLine.isEmpty()) {
                dispatchEventIfPresent();
                return;
            }
            if (rawLine.charAt(0) == ':') {
                return;
            }
            int colon = rawLine.indexOf(':');
            String field;
            String value;
            if (colon < 0) {
                field = rawLine;
                value = "";
            } else {
                field = rawLine.substring(0, colon);
                int valStart = colon + 1;
                if (valStart < rawLine.length() && rawLine.charAt(valStart) == ' ') {
                    valStart++;
                }
                value = rawLine.substring(valStart);
            }
            if ("data".equals(field)) {
                if (hasData) {
                    data.append('\n');
                }
                data.append(value);
                hasData = true;
            }
        }

        private void dispatchEventIfPresent() {
            if (!hasData) {
                return;
            }
            String payload = data.toString();
            data.setLength(0);
            hasData = false;
            onEvent.accept(payload);
            if ("[DONE]".equals(payload)) {
                done = true;
            }
        }
    }

    private Map<String, Object> buildUpstreamBody(ApprovedModel model, OpenAiChatRequest request, boolean stream) {
        Map<String, Object> upstream = new HashMap<>();
        upstream.put("model", model.modelId());
        upstream.put("messages", request.messages());
        upstream.put("stream", stream);
        if (stream) {
            upstream.put("stream_options", Map.of("include_usage", true));
        }
        if (request.temperature() != null) {
            upstream.put("temperature", request.temperature());
        }
        if (request.maxTokens() != null) {
            upstream.put("max_tokens", request.maxTokens());
        }
        if (request.tools() != null && !request.tools().isEmpty()) {
            upstream.put("tools", request.tools());
        }
        if (request.toolChoice() != null) {
            upstream.put("tool_choice", request.toolChoice());
        }
        return upstream;
    }

    private String requireBaseUrl(String provider) {
        String baseUrl = resolveBaseUrl(provider);
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new ProviderErrorException("No base URL configured for provider '" + provider + "'.");
        }
        return baseUrl;
    }

    private String resolveBaseUrl(String provider) {
        if (provider == null) {
            return null;
        }
        String direct = providerBaseUrls.get(provider);
        if (direct != null) {
            return direct;
        }
        String key = provider.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> entry : providerBaseUrls.entrySet()) {
            if (entry.getKey() != null && entry.getKey().toLowerCase(Locale.ROOT).equals(key)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static String trimSlash(String url) {
        if (url.endsWith("/")) {
            return url.substring(0, url.length() - 1);
        }
        return url;
    }

    /** Test helper: returns a defensive copy of configured URLs. */
    Map<String, String> configuredBaseUrls() {
        return new HashMap<>(providerBaseUrls);
    }
}
