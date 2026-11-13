package de.papplic.ccr.gateway;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record OpenAiEmbeddingResponse(
        String object,
        List<Datum> data,
        String model,
        Usage usage
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Datum(String object, int index, List<Double> embedding) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Usage(
            @JsonProperty("prompt_tokens") int promptTokens,
            @JsonProperty("total_tokens") int totalTokens
    ) {
    }
}
