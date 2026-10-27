package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class VersionControllerRBACTest extends BaseIntegrationTest {

    @Autowired
    WebTestClient client;

    private String publishUri() {
        // code-formatter-project is PROJECT-scoped to demo-shop.
        // Bob is EDITOR on demo-shop → RBAC gate opens, service sees already-PUBLISHED → 409.
        return "/api/v1/items/" + TestSeeds.ITEM_CODE_FORMATTER_PROJECT
                + "/versions/" + TestSeeds.VERSION_CODE_FORMATTER_PROJECT + "/publish";
    }

    private String versionsUri() {
        return "/api/v1/items/" + TestSeeds.ITEM_CODE_FORMATTER_PROJECT + "/versions";
    }

    private record CreatedDraft(String id, String versionNumber) { }

    private CreatedDraft createDraft(String token) {
        String versionNumber = "2.1.0-draft-" + UUID.randomUUID().toString().substring(0, 8);
        Map<?, ?> created = client.post().uri(versionsUri())
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "versionNumber", versionNumber,
                        "contentType", "TOOL_DEFINITION",
                        "content", "{\"tool\": \"draft\"}"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(Map.class)
                .returnResult().getResponseBody();
        return new CreatedDraft((String) created.get("id"), versionNumber);
    }

    @Test
    void publishVersion_asEditor_passesRbacGate() {
        // Bob is EDITOR on demo-shop — the RBAC gate opens. The seed version is already PUBLISHED,
        // so the service rejects the transition with 409 CONFLICT (not 403) and no
        // DB state is mutated. A non-403 status proves authorization succeeded.
        client.put().uri(publishUri())
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isEqualTo(409);
    }

    @Test
    void publishVersion_asNonEditor_returns403() {
        // Carol has no project roles — the RBAC gate blocks before the service is reached.
        client.put().uri(publishUri())
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void createVersion_asNonEditor_returns403() {
        // Carol has no project roles — RBAC gate must block version creation with 403 Forbidden.
        client.post().uri(versionsUri())
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "versionNumber", "9.9.9",
                        "contentType", "TOOL_DEFINITION",
                        "content", "{\"tool\": \"malicious\"}"))
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void createVersion_asEditor_passesRbacGate() {
        // Bob is EDITOR on demo-shop — creation succeeds with 201 Created.
        client.post().uri(versionsUri())
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "versionNumber", "2.0.0-draft",
                        "contentType", "TOOL_DEFINITION",
                        "content", "{\"tool\": \"formatter-v2\"}"))
                .exchange()
                .expectStatus().isCreated();
    }

    @Test
    void deprecateVersion_crossItemIdor_returns404() {
        // Bob is EDITOR on demo-shop (ITEM_CODE_FORMATTER_PROJECT), so checkWritePermission passes,
        // but VERSION_COMPANY_STYLE_GUIDE belongs to ITEM_COMPANY_STYLE_GUIDE (TENANT scope).
        // Must return 404 Not Found to prevent cross-item lifecycle manipulation.
        String crossItemDeprecateUri = "/api/v1/items/" + TestSeeds.ITEM_CODE_FORMATTER_PROJECT
                + "/versions/" + TestSeeds.VERSION_COMPANY_STYLE_GUIDE + "/deprecate";

        client.put().uri(crossItemDeprecateUri)
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void updateDraft_asEditor_updatesContentAndKeepsVersionNumber() {
        CreatedDraft draft = createDraft(TestSeeds.BOB_TOKEN);

        client.put().uri(versionsUri() + "/" + draft.id())
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("contentType", "TOOL_DEFINITION", "content", "{\"tool\": \"fixed\"}"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.lifecycle").isEqualTo("DRAFT")
                .jsonPath("$.versionNumber").isEqualTo(draft.versionNumber())
                .jsonPath("$.content").isEqualTo("{\"tool\": \"fixed\"}");
    }

    @Test
    void updatePublishedVersion_returns409() {
        client.put().uri(versionsUri() + "/" + TestSeeds.VERSION_CODE_FORMATTER_PROJECT)
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("contentType", "TOOL_DEFINITION", "content", "{\"tool\": \"changed\"}"))
                .exchange()
                .expectStatus().isEqualTo(409);
    }

    @Test
    void updateDraft_asNonEditor_returns403() {
        CreatedDraft draft = createDraft(TestSeeds.BOB_TOKEN);

        client.put().uri(versionsUri() + "/" + draft.id())
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("contentType", "TOOL_DEFINITION", "content", "{\"tool\": \"changed\"}"))
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void updateDraft_crossItemIdor_returns404() {
        String uri = "/api/v1/items/" + TestSeeds.ITEM_CODE_FORMATTER_PROJECT
                + "/versions/" + TestSeeds.VERSION_COMPANY_STYLE_GUIDE;

        client.put().uri(uri)
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("contentType", "TOOL_DEFINITION", "content", "{\"tool\": \"changed\"}"))
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void deleteDraft_removesItFromTheVersionList() {
        CreatedDraft draft = createDraft(TestSeeds.BOB_TOKEN);

        client.delete().uri(versionsUri() + "/" + draft.id())
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isNoContent();

        var versions = client.get().uri(versionsUri())
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBodyList(Map.class)
                .returnResult().getResponseBody();
        assertThat(versions).noneMatch(version -> draft.id().equals(version.get("id")));
    }

    @Test
    void deletePublishedVersion_returns409() {
        client.delete().uri(versionsUri() + "/" + TestSeeds.VERSION_CODE_FORMATTER_PROJECT)
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isEqualTo(409);
    }

    @Test
    void deleteDraft_asNonEditor_returns403() {
        CreatedDraft draft = createDraft(TestSeeds.BOB_TOKEN);

        client.delete().uri(versionsUri() + "/" + draft.id())
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange()
                .expectStatus().isForbidden();
    }
}
