package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class VersionControllerRBACTest extends BaseIntegrationTest {

    @Autowired
    WebTestClient client;

    private String publishUri() {
        return "/api/v1/items/" + TestSeeds.ITEM_SECURITY_SCANNER
                + "/versions/" + TestSeeds.VERSION_SECURITY_SCANNER + "/publish";
    }

    @Test
    void publishVersion_asEditor_passesRbacGate() {
        // Bob is EDITOR — the RBAC gate opens. The seed version is already PUBLISHED,
        // so the service rejects the transition with 409 CONFLICT (not 403) and no
        // DB state is mutated. A non-403 status proves authorization succeeded.
        client.put().uri(publishUri())
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isEqualTo(409);
    }

    @Test
    void publishVersion_asNonEditor_returns403() {
        // Carol has no roles — the RBAC gate blocks before the service is reached.
        client.put().uri(publishUri())
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange()
                .expectStatus().isForbidden();
    }
}
