package de.papplic.ccr.gateway;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record OpenAiTool(
        String type,
        FunctionDef function
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FunctionDef(String name, String description, Map<String, Object> parameters) {
    }
}
