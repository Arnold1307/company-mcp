package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BundleApiIntegrationTest extends BaseIntegrationTest {
    @Autowired WebTestClient client;

    private final List<UUID> createdItemIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanup() {
        for (UUID id : createdItemIds) {
            try {
                client.delete().uri("/api/v1/items/" + id)
                        .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                        .exchange();
            } catch (Exception ignored) {
            }
        }
        createdItemIds.clear();
    }

    private Map<String, Object> bundle(String name) {
        return Map.of("formatVersion", "1.0", "item", Map.of(
                        "name", name, "displayName", "Imported " + name, "description", "portable",
                        "type", "PROMPT", "scopeType", "USER"),
                "versions", List.of(Map.of("versionNumber", "1.0.0", "channel", "STABLE",
                        "lifecycle", "PUBLISHED", "contentType", "PROMPT_TEMPLATE", "content", "first")));
    }

    @Test
    void importsAtomicallyAndExportsTheServerBundle() {
        String name = "bundle-" + UUID.randomUUID().toString().substring(0, 8);
        Map<?, ?> imported = client.post().uri("/api/v1/items/import")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON).bodyValue(bundle(name))
                .exchange().expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        assertThat(imported.get("imported")).isEqualTo(true);
        UUID itemId = UUID.fromString((String) imported.get("itemId"));
        createdItemIds.add(itemId);

        Map<?, ?> exported = client.get().uri("/api/v1/items/" + itemId + "/export")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange().expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        assertThat(exported.get("formatVersion")).isEqualTo("1.0");
        assertThat((Map<String, Object>) exported.get("item")).containsEntry("name", name).containsEntry("scopeId", null);
        assertThat((List<?>) exported.get("versions")).hasSize(1);

        Map<?, ?> dryRun = client.post().uri("/api/v1/items/import?dryRun=true")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON).bodyValue(bundle(name))
                .exchange().expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        assertThat(dryRun.get("dryRun")).isEqualTo(true);
        assertThat(dryRun.get("imported")).isEqualTo(false);
        assertThat((List<?>) dryRun.get("conflicts")).anySatisfy(value -> assertThat(value.toString()).contains("ITEM_EXISTS"));
    }

    @Test
    void validationConflictWritesNoItems() {
        String name = "bundle-invalid-" + UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> payload = new java.util.HashMap<>(bundle(name));
        payload.put("versions", List.of(
                Map.of("versionNumber", "1.0.0", "contentType", "PROMPT_TEMPLATE", "content", "one"),
                Map.of("versionNumber", "1.0.0", "contentType", "PROMPT_TEMPLATE", "content", "two")));

        Map<?, ?> response = client.post().uri("/api/v1/items/import")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON).bodyValue(payload)
                .exchange().expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        assertThat(response.get("imported")).isEqualTo(false);
        assertThat((List<?>) response.get("conflicts")).anySatisfy(value -> assertThat(value.toString()).contains("DUPLICATE_VERSION"));
        List<Map> items = client.get().uri("/api/v1/items?scope=USER")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange().expectStatus().isOk().expectBodyList(Map.class).returnResult().getResponseBody();
        assertThat(items).noneMatch(item -> name.equals(item.get("name")));
    }

    @Test
    void viewerCannotImportTenantScopedBundle() {
        Map<String, Object> bundle = new java.util.HashMap<>(bundle("viewer-import"));
        Map<String, Object> item = new java.util.HashMap<>((Map<String, Object>) bundle.get("item"));
        item.put("scopeType", "TENANT");
        bundle.put("item", item);
        client.post().uri("/api/v1/items/import")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON).bodyValue(bundle)
                .exchange().expectStatus().isForbidden();
    }
}