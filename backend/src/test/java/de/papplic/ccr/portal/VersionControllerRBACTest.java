package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.Map;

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
}
