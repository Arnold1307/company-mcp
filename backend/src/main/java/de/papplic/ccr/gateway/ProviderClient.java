package de.papplic.ccr.gateway;

import de.papplic.ccr.models.ApprovedModel;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Forwards OpenAI-compatible chat requests to a provider base URL.
 * Base URLs are configured per provider name (tests point them at WireMock).
 */
@Component
public class ProviderClient {

    private final WebClient.Builder webClientBuilder;
    private final Map<String, String> providerBaseUrls;

    public ProviderClient(WebClient.Builder webClientBuilder, GatewayProviderProperties properties) {
        this.webClientBuilder = webClientBuilder;
        this.providerBaseUrls = properties.getBaseUrls() != null ? properties.getBaseUrls() : Map.of();
    }

    public OpenAiChatResponse chatCompletions(ApprovedModel model, OpenAiChatRequest request, int timeoutMs) {
        String baseUrl = requireBaseUrl(model.provider());
        Map<String, Object> upstream = buildUpstreamBody(model, request, false);

        try {
            OpenAiChatResponse response = webClientBuilder.build()
                    .post()
                    .uri(trimSlash(baseUrl) + "/v1/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(upstream)
                    .retrieve()
                    .bodyToMono(OpenAiChatResponse.class)
                    .block(Duration.ofMillis(Math.max(timeoutMs, 1)));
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
        } catch (WebClientResponseException e) {
            throw new ProviderErrorException(
                    "Provider '" + model.provider() + "' returned HTTP " + e.getStatusCode().value(), e);
        } catch (ProviderErrorException e) {
            throw e;
        } catch (Exception e) {
            throw new ProviderErrorException("Provider '" + model.provider() + "' call failed: " + e.getMessage(), e);
        }
    }

    /**
     * Streams provider SSE as ordered data payloads (the JSON after {@code data:}, or {@code [DONE]}).
     */
    public Flux<String> streamChatCompletions(ApprovedModel model, OpenAiChatRequest request, int timeoutMs) {
        String baseUrl = requireBaseUrl(model.provider());
        Map<String, Object> upstream = buildUpstreamBody(model, request, true);

        return webClientBuilder.build()
                .post()
                .uri(trimSlash(baseUrl) + "/v1/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)
                .bodyValue(upstream)
                .retrieve()
                .bodyToFlux(DataBuffer.class)
                .timeout(Duration.ofMillis(Math.max(timeoutMs, 1)))
                .map(buffer -> {
                    byte[] bytes = new byte[buffer.readableByteCount()];
                    buffer.read(bytes);
                    DataBufferUtils.release(buffer);
                    return new String(bytes, StandardCharsets.UTF_8);
                })
                .collect(StringBuilder::new, StringBuilder::append)
                .flatMapMany(sb -> Flux.fromIterable(extractSseDataPayloads(sb.toString())))
                .onErrorMap(WebClientResponseException.class, e ->
                        new ProviderErrorException(
                                "Provider '" + model.provider() + "' returned HTTP " + e.getStatusCode().value(), e))
                .onErrorMap(e -> !(e instanceof ProviderErrorException), e ->
                        new ProviderErrorException(
                                "Provider '" + model.provider() + "' stream failed: " + e.getMessage(), e));
    }

    static List<String> extractSseDataPayloads(String body) {
        List<String> payloads = new ArrayList<>();
        if (body == null || body.isBlank()) {
            return payloads;
        }
        for (String rawLine : body.split("\\R")) {
            String line = rawLine.strip();
            if (line.startsWith("data:")) {
                payloads.add(line.substring("data:".length()).strip());
            }
        }
        return payloads;
    }

    private Map<String, Object> buildUpstreamBody(ApprovedModel model, OpenAiChatRequest request, boolean stream) {
        Map<String, Object> upstream = new HashMap<>();
        upstream.put("model", model.modelId());
        upstream.put("messages", request.messages());
        upstream.put("stream", stream);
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
