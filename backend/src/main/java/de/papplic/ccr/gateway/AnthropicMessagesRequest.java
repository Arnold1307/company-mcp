package de.papplic.ccr.gateway;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AnthropicMessagesRequest(
        String model,
        @JsonProperty("max_tokens") Integer maxTokens,
        Double temperature,
        String system,
        List<Message> messages
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Message(String role, Object content) {
    }

    /** Flattens Anthropic content (string or content blocks) to plain text. */
    static String contentAsText(Object content) {
        if (content == null) {
            return "";
        }
        if (content instanceof String s) {
            return s;
        }
        if (content instanceof List<?> list) {
            StringBuilder sb = new StringBuilder();
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    Object text = map.get("text");
                    if (text != null) {
                        if (!sb.isEmpty()) {
                            sb.append('\n');
                        }
                        sb.append(text);
                    }
                } else if (item != null) {
                    if (!sb.isEmpty()) {
                        sb.append('\n');
                    }
                    sb.append(item);
                }
            }
            return sb.toString();
        }
        return content.toString();
    }
}
