package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Modell-Register über die REST-API: Lesen mit Anmeldung, Pflege nur für ADMIN.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ModelRegistryApiIntegrationTest extends BaseIntegrationTest {

    private static final String TEST_MODEL = "test-registry-it";

    @Autowired
    private WebTestClient client;

    @Test
    void approved_withoutAuthentication_isUnauthorized() {
        client.get().uri("/api/v1/models/approved").exchange().expectStatus().isUnauthorized();
    }

    @Test
    void approved_withPat_returnsSeedModelsForTenant() {
        client.get().uri("/api/v1/models/approved?classification=INTERNAL")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[?(@.modelId=='gpt-4o')]").exists();
    }

    @Test
    void check_reflectsClassificationRules() {
        client.get().uri("/api/v1/models/check?model=gpt-4o&classification=INTERNAL")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.approved").isEqualTo(true);

        client.get().uri("/api/v1/models/check?model=gpt-4o&classification=CONFIDENTIAL")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.approved").isEqualTo(false);
    }

    @Test
    void registry_listAndSave_areAdminOnly() {
        client.get().uri("/api/v1/models/registry")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isForbidden();

        client.put().uri("/api/v1/models/registry")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(approval(TEST_MODEL, "PUBLIC", true))
                .exchange()
                .expectStatus().isForbidden();

        client.get().uri("/api/v1/models/registry")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void registry_admin_approvesAndDeactivatesModel() {
        client.put().uri("/api/v1/models/registry")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(approval(TEST_MODEL, "PUBLIC", true))
                .exchange()
                .expectStatus().isOk();

        client.get().uri("/api/v1/models/check?model=" + TEST_MODEL + "&classification=PUBLIC")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectBody().jsonPath("$.approved").isEqualTo(true);

        // Sperren, ohne zu löschen. Die Freigabe verschwindet sofort.
        client.put().uri("/api/v1/models/registry")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(approval(TEST_MODEL, "PUBLIC", false))
                .exchange()
                .expectStatus().isOk();

        client.get().uri("/api/v1/models/check?model=" + TEST_MODEL + "&classification=PUBLIC")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectBody().jsonPath("$.approved").isEqualTo(false);
    }

    @Test
    void registry_rejectsUnknownClassification() {
        client.put().uri("/api/v1/models/registry")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(approval("test-registry-bad", "SECRET", true))
                .exchange()
                .expectStatus().isBadRequest();
    }

    private static String approval(String modelId, String maxClass, boolean active) {
        return """
                {
                    "modelId": "%s",
                    "displayName": "Test Model",
                    "provider": "Test",
                    "maxClassification": "%s",
                    "hostingType": "PUBLIC_CLOUD",
                    "description": "Integrationstest",
                    "active": %s
                }
                """.formatted(modelId, maxClass, active);
    }
}
