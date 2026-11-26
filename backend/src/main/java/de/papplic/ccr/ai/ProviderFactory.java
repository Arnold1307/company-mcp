package de.papplic.ccr.ai;

import de.papplic.ccr.common.BadInputException;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;

import java.time.Duration;

public final class ProviderFactory {
    private ProviderFactory() {}

    public static ChatModel chat(AiProperties.Provider p, String model, Double temperature, Integer maxTokens,
                                 Integer timeoutSeconds) {
        return chat(p, model, temperature, maxTokens, timeoutSeconds, null);
    }

    public static ChatModel chat(AiProperties.Provider p, String model, Double temperature, Integer maxTokens,
                                 Integer timeoutSeconds, InternalAiGatewayHeaders gateway) {
        Duration timeout = Duration.ofSeconds(timeoutSeconds == null ? 60 : timeoutSeconds);
        if (useGateway(p, gateway)) {
            return OpenAiChatModel.builder().options(OpenAiChatOptions.builder()
                    .baseUrl(gateway.openAiBaseUrl()).apiKey("gateway").model(gateway.chatModel(model))
                    .temperature(temperature).maxTokens(maxTokens).timeout(timeout).maxRetries(0).build())
                    .httpClientBuilderCustomizer(gateway.openAiCustomizer()).build();
        }
        return switch (p.type()) {
            case SCRIPT -> new ScriptChatModel(model);
            case OPENAI_COMPATIBLE, OLLAMA -> OpenAiChatModel.builder().options(OpenAiChatOptions.builder()
                    .baseUrl(normalizeOpenAiUrl(p.baseUrl(), p.type())).apiKey(blankTo(p.apiKey(), "none")).model(model)
                    .temperature(temperature).maxTokens(maxTokens).timeout(timeout).maxRetries(0).build()).build();
            case ANTHROPIC -> AnthropicChatModel.builder().options(AnthropicChatOptions.builder()
                    .apiKey(blankTo(p.apiKey(), "none")).baseUrl(p.baseUrl()).model(model)
                    .temperature(temperature).maxTokens(maxTokens == null ? 4000 : maxTokens).timeout(timeout).build()).build();
            case GOOGLE_GENAI -> throw new BadInputException("UNSUPPORTED_PROVIDER",
                    "Google GenAI ist in diesem Build nicht eingebunden; bitte OpenAI-kompatible, Anthropic- oder Script-Provider nutzen.");
        };
    }

    public static EmbeddingModel embedding(AiProperties.Provider p, String model, Integer timeoutSeconds) {
        return embedding(p, model, timeoutSeconds, null);
    }

    public static EmbeddingModel embedding(AiProperties.Provider p, String model, Integer timeoutSeconds,
                                           InternalAiGatewayHeaders gateway) {
        Duration timeout = Duration.ofSeconds(timeoutSeconds == null ? 20 : timeoutSeconds);
        if (useGateway(p, gateway)) {
            return OpenAiEmbeddingModel.builder().options(OpenAiEmbeddingOptions.builder()
                    .baseUrl(gateway.openAiBaseUrl()).apiKey("gateway").model(gateway.embeddingModel(model))
                    .timeout(timeout).maxRetries(0).build())
                    .httpClientBuilderCustomizer(gateway.openAiCustomizer()).build();
        }
        return switch (p.type()) {
            case SCRIPT -> new ScriptEmbeddingModel(model);
            case OPENAI_COMPATIBLE, OLLAMA -> OpenAiEmbeddingModel.builder().options(OpenAiEmbeddingOptions.builder()
                    .baseUrl(normalizeOpenAiUrl(p.baseUrl(), p.type())).apiKey(blankTo(p.apiKey(), "none")).model(model)
                    .timeout(timeout).maxRetries(0).build()).build();
            case ANTHROPIC, GOOGLE_GENAI -> throw new BadInputException("UNSUPPORTED_EMBEDDING_PROVIDER",
                    "Für Embeddings bitte einen OpenAI-kompatiblen, Ollama- (/v1) oder Skript-Anbieter wählen.");
        };
    }

    /** SCRIPT bleibt lokal. Google GenAI bleibt ungestützt und fällt in den bisherigen Fehlerpfad. */
    private static boolean useGateway(AiProperties.Provider p, InternalAiGatewayHeaders gateway) {
        return gateway != null && gateway.isGateway()
                && p.type() != ProviderType.SCRIPT && p.type() != ProviderType.GOOGLE_GENAI;
    }

    private static String normalizeOpenAiUrl(String baseUrl, ProviderType type) {
        String url = blankTo(baseUrl, type == ProviderType.OLLAMA ? "http://localhost:11434/v1" : "https://api.openai.com/v1");
        if (type == ProviderType.OLLAMA && !url.endsWith("/v1")) {
            return url.replaceAll("/+$", "") + "/v1";
        }
        return url;
    }

    private static String blankTo(String s, String fallback) {
        return s == null || s.isBlank() ? fallback : s;
    }
}
