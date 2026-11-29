package de.papplic.ccr.gateway;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

/**
 * File-backed replies for the reserved alias (WS-03 A-10). Never calls a provider.
 * On only when {@code gateway.test-mode.enabled} is true and no production profile is active.
 */
@Component
public class TestResponseCatalog {

    public static final String ALIAS = "test";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> PRODUCTION_PROFILES = Set.of("prod", "production", "kubernetes");
    private static final String CHAT_RESOURCE = "gateway/fixed-replies/chat-completions.json";
    private static final String EMBEDDINGS_RESOURCE = "gateway/fixed-replies/embeddings.json";
    private final boolean enabled;

    public TestResponseCatalog(Environment environment) {
        boolean production = Arrays.stream(environment.getActiveProfiles())
                .map(profile -> profile.toLowerCase(Locale.ROOT)).anyMatch(PRODUCTION_PROFILES::contains);
        Boolean flag = environment.getProperty("gateway.test-mode.enabled", Boolean.class, Boolean.FALSE);
        this.enabled = !production && Boolean.TRUE.equals(flag);
    }

    public boolean isEnabled() {
        return enabled;
    }

    void requireEnabled() {
        if (!enabled) {
            throw new UnknownAliasException(ALIAS);
        }
    }

    public OpenAiChatResponse chatCompletions() {
        requireEnabled();
        return read(CHAT_RESOURCE, OpenAiChatResponse.class);
    }

    public OpenAiEmbeddingResponse embeddings() {
        requireEnabled();
        return read(EMBEDDINGS_RESOURCE, OpenAiEmbeddingResponse.class);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> messages() {
        OpenAiChatResponse chat = chatCompletions();
        String text = "";
        if (chat.choices() != null && !chat.choices().isEmpty()
                && chat.choices().getFirst().message() != null
                && chat.choices().getFirst().message().content() != null) {
            text = chat.choices().getFirst().message().content();
        }
        int inputTokens = chat.usage() == null ? 0 : chat.usage().promptTokens();
        int outputTokens = chat.usage() == null ? 0 : chat.usage().completionTokens();
        return Map.of(
                "id", chat.id() == null ? "msg-fixed" : chat.id(),
                "type", "message",
                "role", "assistant",
                "content", java.util.List.of(Map.of("type", "text", "text", text)),
                "model", ALIAS,
                "stop_reason", "end_turn",
                "usage", Map.of("input_tokens", inputTokens, "output_tokens", outputTokens));
    }

    private <T> T read(String path, Class<T> type) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return JSON.readValue(in, type);
        } catch (IOException e) {
            throw new IllegalStateException("Missing fixed reply resource: " + path, e);
        }
    }

    public static boolean isTestAlias(String alias) {
        return alias != null && ALIAS.equalsIgnoreCase(alias.trim());
    }
}
