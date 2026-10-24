package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.resolution.ResolutionCache;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Publishing a new version must deprecate the previous PUBLISHED one in the same channel.
 * The partial unique index from V10 makes the order of the two UPDATEs matter, so this
 * test checks the end state through the API.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class VersionPublishIntegrationTest extends BaseIntegrationTest {

    private static final String VERSION_NUMBER = "2.0.0-publish-test";

    @Autowired
    WebTestClient client;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    TransactionTemplate transactionTemplate;

    @Autowired
    ResolutionCache resolutionCache;

    /**
     * The test changes shared seed data. Remove the new version and restore the seeded
     * PUBLISHED one, so the other suites that read the seed see the state they expect.
     * The seed row is restored last, because the partial unique index allows only one PUBLISHED row.
     */
    @AfterEach
    void restoreSeedState() {
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.current_tenant_id', ?, true)",
                    String.class, TestSeeds.TENANT_PAPPLIC.toString());
            jdbcTemplate.update("DELETE FROM tpr_item_version WHERE item_id = ? AND version_number = ?",
                    TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT, VERSION_NUMBER);
            jdbcTemplate.update("UPDATE tpr_item_version SET lifecycle = 'PUBLISHED' WHERE id = ?",
                    TestSeeds.VERSION_COMPANY_STYLE_GUIDE);
        });
        resolutionCache.invalidateAll();
    }

    @Test
    void publishingNewVersion_deprecatesPreviousPublished() {
        String itemId = TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT.toString();
        String previousId = TestSeeds.VERSION_COMPANY_STYLE_GUIDE.toString();

        Map<?, ?> draft = client.post().uri("/api/v1/items/" + itemId + "/versions")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .bodyValue(Map.of(
                        "versionNumber", VERSION_NUMBER,
                        "contentType", "PROMPT_TEMPLATE",
                        "content", "publish test content"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody();
        String newId = (String) draft.get("id");

        client.put().uri("/api/v1/items/" + itemId + "/versions/" + newId + "/publish")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk();

        Map<?, ?> previous = client.get().uri("/api/v1/items/" + itemId + "/versions/" + previousId)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody();
        assertThat(previous.get("lifecycle")).isEqualTo("DEPRECATED");
    }
}
