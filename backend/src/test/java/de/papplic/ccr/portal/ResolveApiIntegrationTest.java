package de.papplic.ccr.portal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ResolveApiIntegrationTest extends BaseIntegrationTest {

    @LocalServerPort
    int port;

    @Autowired
    WebTestClient client;

    private final List<UUID> createdItemIds = new ArrayList<>();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @AfterEach
    void cleanup() {
        for (UUID itemId : createdItemIds) {
            try {
                client.delete().uri("/api/v1/items/" + itemId)
                        .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                        .exchange();
            } catch (Exception ignored) {
            }
        }
        createdItemIds.clear();
    }

    @Test
    void resolveEffectiveSet_includesVersionId() {
        client.get().uri("/api/v1/resolve?projectSlug=demo-shop")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(5)
                .jsonPath("$[0].versionId").isNotEmpty();
    }

    @Test
    void resolve_withSimulatedDraftVersion_includesDraftInEffectiveSet() throws Exception {
        // 1. Create a new item
        var createPayload = Map.of(
                "name", "simulated-preview-tool",
                "displayName", "Simulated Preview Tool",
                "description", "A tool to test publish preview",
                "type", "TOOL",
                "scopeType", "TENANT",
                "scopeId", TestSeeds.TENANT_PAPPLIC.toString()
        );

        byte[] itemBody = client.post().uri("/api/v1/items")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(createPayload)
                .exchange()
                .expectStatus().isCreated()
                .expectBody().returnResult().getResponseBodyContent();

        JsonNode itemNode = objectMapper.readTree(itemBody);
        UUID createdItemId = UUID.fromString(itemNode.get("id").asText());
        createdItemIds.add(createdItemId);

        // 2. Create a DRAFT version for this item
        var versionPayload = Map.of(
                "versionNumber", "1.0.0-draft",
                "contentType", "TOOL_DEFINITION",
                "content", "{\"schema\": 1}"
        );

        byte[] versionBody = client.post().uri("/api/v1/items/" + createdItemId + "/versions")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(versionPayload)
                .exchange()
                .expectStatus().isCreated()
                .expectBody().returnResult().getResponseBodyContent();

        JsonNode versionNode = objectMapper.readTree(versionBody);
        UUID draftVersionId = UUID.fromString(versionNode.get("id").asText());

        // 3. Normal resolve does NOT include un-published item
        client.get().uri("/api/v1/resolve?projectSlug=demo-shop")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[?(@.name == 'simulated-preview-tool')]").doesNotExist();

        // 4. Resolve with simulateVersionId DOES include simulated item
        client.get().uri("/api/v1/resolve?projectSlug=demo-shop&simulateVersionId=" + draftVersionId)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[?(@.name == 'simulated-preview-tool')]").exists()
                .jsonPath("$[?(@.name == 'simulated-preview-tool')].versionNumber").isEqualTo("1.0.0-draft")
                .jsonPath("$[?(@.name == 'simulated-preview-tool')].versionId").isEqualTo(draftVersionId.toString());
    }

    @Test
    void resolve_simulatedVersionNotFound_returns404() {
        client.get().uri("/api/v1/resolve?simulateVersionId=" + UUID.randomUUID())
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNotFound();
    }
}