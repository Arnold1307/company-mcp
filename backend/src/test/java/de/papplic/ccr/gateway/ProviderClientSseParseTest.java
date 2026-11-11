package de.papplic.ccr.gateway;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ProviderClientSseParseTest {

    @Test
    void extractSseDataPayloads_preservesOrder() {
        String body = """
                data: {"choices":[{"delta":{"content":"Hel"}}]}

                data: {"choices":[{"delta":{"content":"lo"}}]}

                data: [DONE]

                """;

        List<String> payloads = ProviderClient.extractSseDataPayloads(body);

        assertThat(payloads).containsExactly(
                "{\"choices\":[{\"delta\":{\"content\":\"Hel\"}}]}",
                "{\"choices\":[{\"delta\":{\"content\":\"lo\"}}]}",
                "[DONE]"
        );
    }
}
