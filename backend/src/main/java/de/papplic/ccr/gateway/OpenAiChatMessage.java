package de.papplic.ccr.gateway;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OpenAiChatMessage(
        String role,
        String content,
        @JsonProperty("tool_calls") List<OpenAiToolCall> toolCalls,
        @JsonProperty("tool_call_id") String toolCallId,
        String name
) {
}
