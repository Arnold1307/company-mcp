package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.gateway.AliasRegistryService;
import de.papplic.ccr.gateway.ModelChangedEventBuffer;
import de.papplic.ccr.models.DataClassification;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Modell-Register über die REST-API: Lesen mit Anmeldung, Pflege nur für ADMIN.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ModelRegistryApiIntegrationTest extends BaseIntegrationTest {

    private static final String TEST_MODEL = "test-registry-it";

    @Autowired
    private WebTestClient client;

    @Autowired
    private ModelChangedEventBuffer modelChangedEventBuffer;

    @Autowired
    private AliasRegistryService aliasRegistryService;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private TransactionTemplate transactionTemplate;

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
    void registry_aliasChange_emitsModelChangedAndNextResolveUsesNewModel() {
        modelChangedEventBuffer.clear();
        putApproval("ws03-t10-old", "ws03-t10");
        assertThat(modelChangedEventBuffer.snapshot()).isEmpty();

        putApproval("ws03-t10-new", "ws03-t10");

        assertThat(modelChangedEventBuffer.snapshot()).hasSize(1);
        Map<String, Object> envelope = modelChangedEventBuffer.snapshot().getFirst();
        assertThat(envelope.get("event_type")).isEqualTo("model.changed");
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) envelope.get("payload");
        assertThat(payload)
                .containsEntry("alias", "ws03-t10")
                .containsEntry("data_classification", "INTERNAL")
                .containsEntry("old_model_id", "ws03-t10-old")
                .containsEntry("new_model_id", "ws03-t10-new")
                .containsEntry("tenant_id", TestSeeds.TENANT_PAPPLIC.toString());

        assertThat(aliasRegistryService
                .resolve(TestSeeds.TENANT_PAPPLIC, "ws03-t10", DataClassification.INTERNAL)
                .model().modelId()).isEqualTo("ws03-t10-new");

        String storedNew = transactionTemplate.execute(status -> {
            activate(TestSeeds.TENANT_PAPPLIC);
            return (String) entityManager.createNativeQuery(
                            "SELECT envelope -> 'payload' ->> 'new_model_id' FROM sdlc_event "
                                    + "WHERE event_type = 'model.changed' "
                                    + "AND envelope -> 'payload' ->> 'alias' = 'ws03-t10'")
                    .getSingleResult();
        });
        assertThat(storedNew).isEqualTo("ws03-t10-new");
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

    private void putApproval(String modelId, String alias) {
        client.put().uri("/api/v1/models/registry")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(approval(modelId, "INTERNAL", true, alias))
                .exchange()
                .expectStatus().isOk();
    }

    private void activate(UUID tenantId) {
        entityManager.createNativeQuery("SELECT set_config('app.current_tenant_id', :id, true)")
                .setParameter("id", tenantId.toString())
                .getSingleResult();
    }

    private static String approval(String modelId, String maxClass, boolean active) {
        return approval(modelId, maxClass, active, null);
    }

    private static String approval(String modelId, String maxClass, boolean active, String alias) {
        String aliasField = alias == null ? "" : ",\n                    \"alias\": \"%s\"".formatted(alias);
        return """
                {
                    "modelId": "%s",
                    "displayName": "Test Model",
                    "provider": "OpenAI",
                    "maxClassification": "%s",
                    "hostingType": "PUBLIC_CLOUD",
                    "description": "Integrationstest",
                    "active": %s%s
                }
                """.formatted(modelId, maxClass, active, aliasField);
    }
}
