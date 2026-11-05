package de.papplic.ccr.models;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelComparisonServiceTest {

    private static final String SKILL_HASH = "a".repeat(64);
    private static final String DATASET_VERSION = "eval.v1";
    private static final java.util.UUID TENANT = de.papplic.ccr.TestSeeds.TENANT_PAPPLIC;

    private FakeRegistry registry;
    private ModelComparisonService service;

    /**
     * In-Test-Freigabetabelle. Die Datenbank-Registry ist in {@link ModelRegistryTest} geprüft.
     * Hier geht es nur um die Vergleichslogik.
     */
    static class FakeRegistry extends ModelRegistryService {
        private final java.util.Map<String, ApprovedModel> models = new java.util.HashMap<>();

        FakeRegistry() {
            super(null, null, null);
            models.put("ollama/llama3", new ApprovedModel("ollama/llama3", "Llama 3", "Ollama",
                    DataClassification.RESTRICTED, "ON_PREMISE_LOCAL", "", true));
            models.put("deepseek-r1-local", new ApprovedModel("deepseek-r1-local", "DeepSeek", "Local",
                    DataClassification.RESTRICTED, "ON_PREMISE_LOCAL", "", true));
            models.put("gpt-4o", new ApprovedModel("gpt-4o", "GPT-4o", "OpenAI",
                    DataClassification.INTERNAL, "PUBLIC_CLOUD", "", true));
        }

        @Override
        public ModelComplianceResult checkCompliance(java.util.UUID tenantId, String modelId,
                                                     DataClassification required) {
            ApprovedModel m = models.get(modelId);
            if (m == null) {
                return new ModelComplianceResult(false, modelId, required, null,
                        "Modell '" + modelId + "' ist im Unternehmens-Modellregister nicht registriert oder nicht freigegeben.");
            }
            if (!m.maxClassification().allows(required)) {
                return new ModelComplianceResult(false, modelId, required, m.maxClassification(),
                        "Modell '" + modelId + "' ist nur bis zur Datenklasse '" + m.maxClassification()
                                + "' zugelassen, angefordert ist jedoch '" + required + "'.");
            }
            return new ModelComplianceResult(true, modelId, required, m.maxClassification(),
                    "Modell '" + modelId + "' ist für Datenklasse '" + required + "' freigegeben.");
        }
    }

    @BeforeEach
    void setUp() {
        registry = new FakeRegistry();
        service = new ModelComparisonService(registry);
    }

    @Test
    void record_ollamaLlama3Restricted_isStoredAndSecondListReturnsIt() {
        ModelComparison stored = service.record(TENANT, 
                "ollama/llama3",
                "3.1",
                "RESTRICTED",
                DATASET_VERSION,
                SKILL_HASH,
                1.0,
                0.0);

        assertThat(stored.id()).isNotNull();
        assertThat(stored.modelId()).isEqualTo("ollama/llama3");
        assertThat(stored.dataClassification()).isEqualTo(DataClassification.RESTRICTED);
        assertThat(stored.recordedAt()).isNotNull();

        service.list();
        List<ModelComparison> second = service.list();
        assertThat(second).containsExactly(stored);
        assertThat(second.get(0).skillHash()).isEqualTo(SKILL_HASH);
        assertThat(second.get(0).qualityScore()).isEqualTo(1.0);
        assertThat(second.get(0).costEur()).isEqualTo(0.0);
    }

    @Test
    void record_gpt4oRestricted_isRejectedAndListStaysEmpty() {
        ModelComplianceResult compliance = registry.checkCompliance(TENANT, "gpt-4o", DataClassification.RESTRICTED);
        assertThat(compliance.approved()).isFalse();

        assertThatThrownBy(() -> service.record(TENANT, 
                "gpt-4o",
                null,
                "RESTRICTED",
                DATASET_VERSION,
                SKILL_HASH,
                0.5,
                1.0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(compliance.message());

        assertThat(service.list()).isEmpty();
    }

    @Test
    void record_rejectsInvalidScoreCostAndSkillHashWithoutStoring() {
        assertThatThrownBy(() -> service.record(TENANT, 
                "ollama/llama3",
                null,
                "RESTRICTED",
                DATASET_VERSION,
                SKILL_HASH,
                1.1,
                0.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(service.list()).isEmpty();

        assertThatThrownBy(() -> service.record(TENANT, 
                "ollama/llama3",
                null,
                "RESTRICTED",
                DATASET_VERSION,
                SKILL_HASH,
                1.0,
                -0.01))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(service.list()).isEmpty();

        assertThatThrownBy(() -> service.record(TENANT, 
                "ollama/llama3",
                null,
                "RESTRICTED",
                DATASET_VERSION,
                "g".repeat(64),
                1.0,
                0.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(service.list()).isEmpty();
    }

    @Test
    void record_blankModelId_isRejectedAndStoresNothing() {
        assertThatThrownBy(() -> service.record(TENANT, 
                "  ",
                null,
                "RESTRICTED",
                DATASET_VERSION,
                SKILL_HASH,
                0.0,
                0.0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("modelId must not be blank");
        assertThat(service.list()).isEmpty();
    }

    @Test
    void list_returnsRecordsInInsertionOrder() {
        ModelComparison first = service.record(TENANT, 
                "ollama/llama3", null, "RESTRICTED", DATASET_VERSION, SKILL_HASH, 0.0, 0.0);
        ModelComparison second = service.record(TENANT, 
                "deepseek-r1-local", null, "RESTRICTED", "set/v2", "b".repeat(64), 0.25, 1.5);
        assertThat(service.list()).containsExactly(first, second);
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
