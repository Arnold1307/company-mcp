package de.papplic.ccr.ai;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Ausgehende Skill- und Eval-Aufrufe tragen Datenklasse und traceparent; im Gateway-Modus den Alias. */
class InternalAiGatewayHeadersTest {

    private static final String TENANT = "a1a1a1a1-0000-4000-8000-000000000001";
    private static final String TRACEPARENT = "00-[0-9a-f]{32}-[0-9a-f]{16}-01";
    private static final String CHAT_JSON = """
            {"id":"chatcmpl-test","object":"chat.completion","created":1710000000,"model":"standard",
             "choices":[{"index":0,"message":{"role":"assistant","content":"ok"},"finish_reason":"stop"}],
             "usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}
            """;
    private static final String EMBEDDING_JSON = """
            {"object":"list","data":[{"object":"embedding","index":0,"embedding":[0.5,0.25,0.75,1.0]}],
             "model":"embedding","usage":{"prompt_tokens":1,"total_tokens":1}}
            """;

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void openaiChatSendsDataClassTraceparentAndAlias() throws Exception {
        Captured captured = start();
        ChatModel model = registry(captured.port(), "openrouter", ProviderType.OPENAI_COMPATIBLE)
                .chat("openrouter", "anthropic/claude-sonnet-5", route("openrouter", "anthropic/claude-sonnet-5"));

        ChatResponse response = model.call(new Prompt(List.of(new UserMessage("hi"))));

        assertThat(captured.path.get()).isEqualTo("/llm/v1/chat/completions");
        assertThat(captured.body.get()).contains("\"standard\"").doesNotContain("claude-sonnet").doesNotContain("sk-provider");
        assertGatewayHeaders(captured.headers.get());
        assertThat(response.getResult().getOutput().getText()).isEqualTo("ok");
        close(model);
    }

    @Test
    void anthropicChatUsesOpenAiCompletionsPath() throws Exception {
        Captured captured = start();
        ChatModel model = registry(captured.port(), "anthropic", ProviderType.ANTHROPIC)
                .chat("anthropic", "anthropic/claude-sonnet-4-5", route("anthropic", "anthropic/claude-sonnet-4-5"));

        model.call(new Prompt(List.of(new UserMessage("hi"))));

        assertThat(captured.path.get()).isEqualTo("/llm/v1/chat/completions");
        assertThat(captured.body.get()).contains("\"standard\"").doesNotContain("claude-sonnet-4-5");
        assertGatewayHeaders(captured.headers.get());
        close(model);
    }

    @Test
    void embeddingCallUsesEmbeddingAlias() throws Exception {
        Captured captured = start();
        EmbeddingModel model = registry(captured.port(), "anthropic", ProviderType.ANTHROPIC)
                .embedding("anthropic", "text-embedding-3-small", 10);

        float[] vector = model.embed("hallo");

        assertThat(captured.path.get()).isEqualTo("/llm/v1/embeddings");
        assertThat(captured.body.get()).contains("\"embedding\"").doesNotContain("text-embedding-3-small");
        assertGatewayHeaders(captured.headers.get());
        assertThat(vector).containsExactly(0.5f, 0.25f, 0.75f, 1.0f);
        close(model);
    }

    @Test
    void restClientCustomizerCarriesDataClassAndTraceparent() throws Exception {
        Captured captured = start();
        RestClient.Builder builder = RestClient.builder().baseUrl("http://127.0.0.1:" + captured.port());
        headers(captured.port()).restClientCustomizer().customize(builder);

        builder.build().get().uri("/ping").retrieve().toBodilessEntity();

        assertThat(captured.path.get()).isEqualTo("/ping");
        assertGatewayHeaders(captured.headers.get());
    }

    @Test
    void scriptProviderStaysLocalWhenGatewayIsOn() throws Exception {
        Captured captured = start();
        ChatModel model = registry(captured.port(), "script", ProviderType.SCRIPT)
                .chat("script", "ping", route("script", "ping"));

        ChatResponse response = model.call(new Prompt(List.of(new UserMessage("hi"))));

        assertThat(captured.hits.get()).isZero();
        assertThat(response.getResult().getOutput().getText()).contains("ok");
        close(model);
    }

    @Test
    void plainModelNamePassesThroughAndProviderIdBecomesAlias() {
        InternalAiGatewayHeaders headers = headers(9);
        assertThat(headers.chatModel("chat")).isEqualTo("chat");
        assertThat(headers.chatModel("anthropic/claude-sonnet-5")).isEqualTo("standard");
        assertThat(headers.chatModel("ollama:llama3")).isEqualTo("standard");
        assertThat(headers.embeddingModel("text-embedding-3-small")).isEqualTo("embedding");
    }

    @Test
    void missingGatewaySettingsFailFast() {
        InternalAiGatewayProperties blank = new InternalAiGatewayProperties();
        assertThat(new InternalAiGatewayHeaders(blank).isGateway()).isFalse();
        assertThat(new InternalAiGatewayHeaders(blank).chatModel("anthropic/claude-sonnet-5"))
                .isEqualTo("anthropic/claude-sonnet-5");

        InternalAiGatewayProperties noTenant = configured("http://127.0.0.1:9/llm");
        noTenant.setTenantId("");
        assertThatThrownBy(() -> new InternalAiGatewayHeaders(noTenant))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("KANON_AI_GATEWAY_TENANT_ID fehlt.");

        InternalAiGatewayProperties badTenant = configured("http://127.0.0.1:9/llm");
        badTenant.setTenantId("kein-uuid");
        assertThatThrownBy(() -> new InternalAiGatewayHeaders(badTenant))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("KANON_AI_GATEWAY_TENANT_ID muss eine UUID sein.");

        InternalAiGatewayProperties noBase = configured("  ");
        assertThatThrownBy(() -> new InternalAiGatewayHeaders(noBase))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("KANON_AI_GATEWAY_BASE_URL fehlt.");

        InternalAiGatewayProperties badClass = configured("http://127.0.0.1:9/llm");
        badClass.setDataClass("geheim");
        assertThatThrownBy(() -> new InternalAiGatewayHeaders(badClass))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("KANON_AI_DATA_CLASS muss oeffentlich, intern, vertraulich oder personenbezogen sein.");
    }

    private Captured start() throws IOException {
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<Headers> seen = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        AtomicInteger hits = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            hits.incrementAndGet();
            String requestPath = exchange.getRequestURI().getPath();
            path.set(requestPath);
            seen.set(exchange.getRequestHeaders());
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = (requestPath.contains("embedding") ? EMBEDDING_JSON : CHAT_JSON)
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        return new Captured(server.getAddress().getPort(), path, seen, body, hits);
    }

    private static void assertGatewayHeaders(Headers headers) {
        assertThat(headers.getFirst(InternalAiGatewayHeaders.HEADER_DATA_CLASS)).isEqualTo("vertraulich");
        assertThat(headers.getFirst(InternalAiGatewayHeaders.HEADER_SOURCE)).isEqualTo(InternalAiGatewayHeaders.SOURCE);
        assertThat(headers.getFirst(InternalAiGatewayHeaders.HEADER_TOKEN)).isEqualTo("service-token");
        assertThat(headers.getFirst(InternalAiGatewayHeaders.HEADER_TENANT)).isEqualTo(TENANT);
        assertThat(headers.getFirst(InternalAiGatewayHeaders.HEADER_TRACEPARENT)).matches(TRACEPARENT);
        assertThat(headers.getFirst("Authorization")).isNull();
    }

    private static ModelRegistry registry(int port, String name, ProviderType type) {
        AiProperties.Provider provider = new AiProperties.Provider(
                type, "https://api.openai.com/v1", "sk-provider-secret", DataBoundary.EXTERNAL, Map.of());
        AiProperties props = new AiProperties(DataBoundary.EXTERNAL, null, Map.of(name, provider), Map.of());
        return new ModelRegistry(props, headers(port));
    }

    private static AiModels.ResolvedRoute route(String provider, String model) {
        return new AiModels.ResolvedRoute(provider, model, 0.2, 32, 10, null, null);
    }

    private static InternalAiGatewayHeaders headers(int port) {
        return new InternalAiGatewayHeaders(configured("http://127.0.0.1:" + port + "/llm"));
    }

    private static InternalAiGatewayProperties configured(String baseUrl) {
        InternalAiGatewayProperties properties = new InternalAiGatewayProperties();
        properties.setToken("service-token");
        properties.setTenantId(TENANT);
        properties.setBaseUrl(baseUrl);
        properties.setAlias("standard");
        properties.setDataClass("vertraulich");
        return properties;
    }

    private static void close(Object model) throws Exception {
        if (model instanceof AutoCloseable closeable) {
            closeable.close();
        }
    }

    private record Captured(
            int port,
            AtomicReference<String> path,
            AtomicReference<Headers> headers,
            AtomicReference<String> body,
            AtomicInteger hits
    ) {}
}
