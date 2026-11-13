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
 * File-backed responses for alias {@code test} (WS-03 A-10). Never calls a provider.
 */
@Component
public class TestResponseCatalog {

    public static final String ALIAS = "test";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> PRODUCTION_PROFILES = Set.of("prod", "production", "kubernetes");
    private final boolean enabled;

    public TestResponseCatalog(Environment environment) {
        boolean production = Arrays.stream(environment.getActiveProfiles())
                .map(profile -> profile.toLowerCase(Locale.ROOT)).anyMatch(PRODUCTION_PROFILES::contains);
        this.enabled = !production && environment.getProperty("gateway.test-mode.enabled", Boolean.class,
                environment.matchesProfiles("test"));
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
        return read("gateway/test-responses/chat-completions.json", OpenAiChatResponse.class);
    }

    public OpenAiEmbeddingResponse embeddings() {
        requireEnabled();
        return read("gateway/test-responses/embeddings.json", OpenAiEmbeddingResponse.class);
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
                "id", chat.id() == null ? "msg-test" : chat.id(),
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
            throw new IllegalStateException("Missing test response resource: " + path, e);
        }
    }

    public static boolean isTestAlias(String alias) {
        return alias != null && ALIAS.equalsIgnoreCase(alias.trim());
    }
}
