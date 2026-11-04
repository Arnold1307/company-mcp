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

    private ModelRegistryService registry;
    private ModelComparisonService service;

    @BeforeEach
    void setUp() {
        registry = new ModelRegistryService();
        service = new ModelComparisonService(registry);
    }

    @Test
    void record_ollamaLlama3Restricted_isStoredAndSecondListReturnsIt() {
        ModelComparison stored = service.record(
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
        ModelComplianceResult compliance = registry.checkCompliance("gpt-4o", DataClassification.RESTRICTED);
        assertThat(compliance.approved()).isFalse();

        assertThatThrownBy(() -> service.record(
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
        assertThatThrownBy(() -> service.record(
                "ollama/llama3",
                null,
                "RESTRICTED",
                DATASET_VERSION,
                SKILL_HASH,
                1.1,
                0.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(service.list()).isEmpty();

        assertThatThrownBy(() -> service.record(
                "ollama/llama3",
                null,
                "RESTRICTED",
                DATASET_VERSION,
                SKILL_HASH,
                1.0,
                -0.01))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(service.list()).isEmpty();

        assertThatThrownBy(() -> service.record(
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
        assertThatThrownBy(() -> service.record(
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
        ModelComparison first = service.record(
                "ollama/llama3", null, "RESTRICTED", DATASET_VERSION, SKILL_HASH, 0.0, 0.0);
        ModelComparison second = service.record(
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
