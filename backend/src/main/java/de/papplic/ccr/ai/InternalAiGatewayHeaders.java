package de.papplic.ccr.ai;

import okhttp3.Interceptor;
import org.slf4j.MDC;
import org.springframework.ai.openai.http.okhttp.OpenAiHttpClientBuilderCustomizer;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Header für Aufrufe von Skill-Katalog, persönlichen Skills und Eval an company-mcp
 * {@code /llm/v1/*}. Spring AI 2 spricht OpenAI über OkHttp, deshalb hängt
 * {@link #openAiCustomizer()} am Modell. {@link #restClientCustomizer()} ist der
 * Boot-Haken für denselben Header-Satz.
 */
@Component
public final class InternalAiGatewayHeaders {

    public static final String HEADER_TOKEN = "X-Company-Mcp-Token";
    public static final String HEADER_TENANT = "X-SDLC-Tenant-Id";
    public static final String HEADER_DATA_CLASS = "X-SDLC-Data-Class";
    public static final String HEADER_SOURCE = "X-SDLC-Source";
    public static final String HEADER_TRACEPARENT = "traceparent";
    public static final String SOURCE = "kanon";

    private static final Set<String> DATA_CLASSES = Set.of(
            "oeffentlich", "intern", "vertraulich", "personenbezogen");

    private final InternalAiGatewayProperties properties;

    public InternalAiGatewayHeaders(InternalAiGatewayProperties properties) {
        this.properties = properties;
        dataClass();
        if (properties.isGateway()) {
            serviceToken();
            tenant();
            properties.openAiBaseUrl();
        }
    }

    public boolean isGateway() {
        return properties.isGateway();
    }

    /**
     * Anbieter-IDs ({@code /} oder {@code :}) werden zum Alias. Ein schlichter Name bleibt stehen.
     * Ohne Gateway bleibt der angeforderte Name unverändert.
     */
    public String chatModel(String requested) {
        if (!properties.isGateway()) {
            return requested;
        }
        if (requested != null && !requested.isBlank()
                && requested.indexOf('/') < 0 && requested.indexOf(':') < 0) {
            return requested.trim();
        }
        String alias = properties.getAlias();
        return alias == null || alias.isBlank() ? "standard" : alias.trim();
    }

    /** Gateway-Embeddings nutzen immer den Alias {@code embedding}. */
    public String embeddingModel(String requested) {
        if (!properties.isGateway()) {
            return requested;
        }
        return "embedding";
    }

    public String openAiBaseUrl() {
        return properties.openAiBaseUrl();
    }

    public OpenAiHttpClientBuilderCustomizer openAiCustomizer() {
        return builder -> builder.interceptor(okHttpInterceptor());
    }

    public Interceptor okHttpInterceptor() {
        return chain -> {
            okhttp3.Request.Builder builder = chain.request().newBuilder();
            apply(new OkSink(builder));
            return chain.proceed(builder.build());
        };
    }

    public RestClientCustomizer restClientCustomizer() {
        ClientHttpRequestInterceptor interceptor = this::interceptRest;
        return builder -> builder.requestInterceptor(interceptor);
    }

    private ClientHttpResponse interceptRest(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        apply(new RestSink(request));
        return execution.execute(request, body);
    }

    private void apply(HeaderSink sink) {
        sink.set(HEADER_DATA_CLASS, dataClass());
        sink.set(HEADER_SOURCE, SOURCE);
        sink.set(HEADER_TRACEPARENT, traceparent());
        if (!properties.isGateway()) {
            return;
        }
        sink.remove(HttpHeaders.AUTHORIZATION);
        sink.set(HEADER_TOKEN, serviceToken());
        sink.set(HEADER_TENANT, tenant());
    }

    private String dataClass() {
        String value = properties.getDataClass();
        if (value == null || value.isBlank()) {
            return "vertraulich";
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (!DATA_CLASSES.contains(normalized)) {
            throw new IllegalStateException(
                    "KANON_AI_DATA_CLASS muss oeffentlich, intern, vertraulich oder personenbezogen sein.");
        }
        return normalized;
    }

    private String serviceToken() {
        String token = properties.getToken();
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("KANON_AI_GATEWAY_TOKEN fehlt.");
        }
        return token.trim();
    }

    private String tenant() {
        String tenant = properties.getTenantId();
        if (tenant == null || tenant.isBlank()) {
            throw new IllegalStateException("KANON_AI_GATEWAY_TENANT_ID fehlt.");
        }
        try {
            return UUID.fromString(tenant.trim()).toString();
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("KANON_AI_GATEWAY_TENANT_ID muss eine UUID sein.");
        }
    }

    private static String traceparent() {
        String traceId = MDC.get("traceId");
        String spanId = MDC.get("spanId");
        if (traceId != null && traceId.matches("[0-9a-f]{32}")
                && spanId != null && spanId.matches("[0-9a-f]{16}")) {
            return "00-" + traceId + "-" + spanId + "-01";
        }
        String random = UUID.randomUUID().toString().replace("-", "");
        String generatedSpan = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return "00-" + random + "-" + generatedSpan + "-01";
    }

    private interface HeaderSink {
        void set(String name, String value);

        void remove(String name);
    }

    private record OkSink(okhttp3.Request.Builder builder) implements HeaderSink {
        @Override
        public void set(String name, String value) {
            builder.header(name, value);
        }

        @Override
        public void remove(String name) {
            builder.removeHeader(name);
        }
    }

    private record RestSink(HttpRequest request) implements HeaderSink {
        @Override
        public void set(String name, String value) {
            request.getHeaders().set(name, value);
        }

        @Override
        public void remove(String name) {
            request.getHeaders().remove(name);
        }
    }
}
