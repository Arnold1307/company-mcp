package de.papplic.ccr.models;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.iam.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Vergleichslog in der Datenbank (V15). Der Seed-Mandant hat die Freigaben aus V14.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ModelComparisonServiceTest extends BaseIntegrationTest {

    private static final String SKILL_HASH = "a".repeat(64);
    private static final String DATASET_VERSION = "eval.v1";
    private static final UUID TENANT = TestSeeds.TENANT_PAPPLIC;

    @Autowired
    private ModelComparisonService service;

    @Autowired
    private ModelRegistryService registry;

    @Autowired
    private TenantContext tenantContext;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @PersistenceContext
    private EntityManager entityManager;

    @BeforeEach
    void leereVergleichslogDesMandanten() {
        transactionTemplate.execute(status -> {
            tenantContext.activate(TENANT);
            entityManager.createNativeQuery("DELETE FROM tpr_model_comparison").executeUpdate();
            return null;
        });
    }

    @Test
    void record_ollamaLlama3Restricted_isStoredAndReadBackEqual() {
        ModelComparison stored = service.record(TENANT,
                "ollama/llama3", "3.1", "RESTRICTED", DATASET_VERSION, SKILL_HASH, 1.0, 0.0);

        assertThat(stored.id()).isNotNull();
        assertThat(stored.modelId()).isEqualTo("ollama/llama3");
        assertThat(stored.dataClassification()).isEqualTo(DataClassification.RESTRICTED);
        assertThat(stored.recordedAt()).isNotNull();

        List<ModelComparison> stored2 = service.list(TENANT);
        assertThat(stored2).containsExactly(stored);
        assertThat(stored2.get(0).skillHash()).isEqualTo(SKILL_HASH);
        assertThat(stored2.get(0).qualityScore()).isEqualTo(1.0);
        assertThat(stored2.get(0).costEur()).isEqualTo(0.0);
    }

    @Test
    void record_gpt4oRestricted_isRejectedAndListStaysEmpty() {
        ModelComplianceResult compliance = registry.checkCompliance(TENANT, "gpt-4o", DataClassification.RESTRICTED);
        assertThat(compliance.approved()).isFalse();

        assertThatThrownBy(() -> service.record(TENANT,
                "gpt-4o", null, "RESTRICTED", DATASET_VERSION, SKILL_HASH, 0.5, 1.0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(compliance.message());

        assertThat(service.list(TENANT)).isEmpty();
    }

    @Test
    void record_rejectsInvalidScoreCostAndSkillHashWithoutStoring() {
        assertThatThrownBy(() -> service.record(TENANT,
                "ollama/llama3", null, "RESTRICTED", DATASET_VERSION, SKILL_HASH, 1.1, 0.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(service.list(TENANT)).isEmpty();

        assertThatThrownBy(() -> service.record(TENANT,
                "ollama/llama3", null, "RESTRICTED", DATASET_VERSION, SKILL_HASH, 1.0, -0.01))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(service.list(TENANT)).isEmpty();

        assertThatThrownBy(() -> service.record(TENANT,
                "ollama/llama3", null, "RESTRICTED", DATASET_VERSION, "g".repeat(64), 1.0, 0.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(service.list(TENANT)).isEmpty();
    }

    @Test
    void record_blankModelId_isRejectedAndStoresNothing() {
        assertThatThrownBy(() -> service.record(TENANT,
                "  ", null, "RESTRICTED", DATASET_VERSION, SKILL_HASH, 0.0, 0.0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("modelId must not be blank");
        assertThat(service.list(TENANT)).isEmpty();
    }

    @Test
    void list_returnsRecordsInInsertionOrder() {
        ModelComparison first = service.record(TENANT,
                "ollama/llama3", null, "RESTRICTED", DATASET_VERSION, SKILL_HASH, 0.0, 0.0);
        ModelComparison second = service.record(TENANT,
                "deepseek-r1-local", null, "RESTRICTED", "set/v2", "b".repeat(64), 0.25, 1.5);
        assertThat(service.list(TENANT)).containsExactly(first, second);
    }

    @Test
    void list_isIsolatedPerTenant() {
        service.record(TENANT, "ollama/llama3", null, "RESTRICTED", DATASET_VERSION, SKILL_HASH, 0.5, 0.1);

        assertThat(service.list(TENANT)).hasSize(1);
        assertThat(service.list(UUID.randomUUID())).isEmpty();
    }

    @Test
    void serviceSourceDoesNotImportHttpClientOrModelSdk() throws IOException {
        String source = Files.readString(serviceSource());
        assertThat(source).doesNotContain("java.net.http");
        assertThat(source).doesNotContain("HttpClient");
        assertThat(source).doesNotContain("WebClient");
        assertThat(source).doesNotContain("RestClient");
        assertThat(source).doesNotContain("RestTemplate");
        assertThat(source).doesNotContain("org.springframework.ai");
        assertThat(source).doesNotContain("openai");
        assertThat(source).doesNotContain("anthropic");
        assertThat(source).doesNotContain("langchain");
        assertThat(source).doesNotContain("import ollama");
    }

    private static Path serviceSource() {
        Path relative = Path.of("src/main/java/de/papplic/ccr/models/ModelComparisonService.java");
        if (Files.exists(relative)) {
            return relative;
        }
        Path fromRepo = Path.of("backend/src/main/java/de/papplic/ccr/models/ModelComparisonService.java");
        if (Files.exists(fromRepo)) {
            return fromRepo;
        }
        throw new IllegalStateException("ModelComparisonService.java not found from " + Path.of("").toAbsolutePath());
    }
}
