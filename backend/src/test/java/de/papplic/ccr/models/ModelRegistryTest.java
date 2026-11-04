package de.papplic.ccr.models;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelRegistryTest {

    private ModelRegistryService registry;

    @BeforeEach
    void setUp() {
        registry = new ModelRegistryService();
    }

    @Test
    void dataClassification_hierarchyRules() {
        assertThat(DataClassification.RESTRICTED.allows(DataClassification.RESTRICTED)).isTrue();
        assertThat(DataClassification.RESTRICTED.allows(DataClassification.CONFIDENTIAL)).isTrue();
        assertThat(DataClassification.RESTRICTED.allows(DataClassification.INTERNAL)).isTrue();
        assertThat(DataClassification.RESTRICTED.allows(DataClassification.PUBLIC)).isTrue();

        assertThat(DataClassification.CONFIDENTIAL.allows(DataClassification.RESTRICTED)).isFalse();
        assertThat(DataClassification.CONFIDENTIAL.allows(DataClassification.CONFIDENTIAL)).isTrue();
        assertThat(DataClassification.CONFIDENTIAL.allows(DataClassification.INTERNAL)).isTrue();

        assertThat(DataClassification.INTERNAL.allows(DataClassification.CONFIDENTIAL)).isFalse();
        assertThat(DataClassification.INTERNAL.allows(DataClassification.INTERNAL)).isTrue();
        assertThat(DataClassification.INTERNAL.allows(DataClassification.PUBLIC)).isTrue();

        assertThat(DataClassification.PUBLIC.allows(DataClassification.INTERNAL)).isFalse();
        assertThat(DataClassification.PUBLIC.allows(DataClassification.PUBLIC)).isTrue();
    }

    @Test
    void getAllApprovedModels_returnsActiveModels() {
        List<ApprovedModel> all = registry.getAllApprovedModels();
        assertThat(all).isNotEmpty();
        assertThat(all).extracting(ApprovedModel::modelId)
                .contains("ollama/llama3", "deepseek-r1-local", "azure/gpt-4o", "aws/claude-3-5-sonnet", "gpt-4o", "claude-3-5-sonnet");
    }

    @Test
    void getApprovedModelsForRestricted_returnsOnlyRestrictedModels() {
        List<ApprovedModel> restrictedModels = registry.getApprovedModelsForClassification(DataClassification.RESTRICTED);
        assertThat(restrictedModels).extracting(ApprovedModel::modelId)
                .contains("ollama/llama3", "deepseek-r1-local", "ollama/mistral")
                .doesNotContain("azure/gpt-4o", "aws/claude-3-5-sonnet", "gpt-4o", "claude-3-5-sonnet");
    }

    @Test
    void getApprovedModelsForConfidential_includesRestrictedAndConfidential() {
        List<ApprovedModel> confidentialModels = registry.getApprovedModelsForClassification(DataClassification.CONFIDENTIAL);
        assertThat(confidentialModels).extracting(ApprovedModel::modelId)
                .contains("azure/gpt-4o", "aws/claude-3-5-sonnet", "ollama/llama3", "deepseek-r1-local")
                .doesNotContain("gpt-4o", "claude-3-5-sonnet");
    }

    @Test
    void getApprovedModelsForInternal_includesInternalAndHigher() {
        List<ApprovedModel> internalModels = registry.getApprovedModelsForClassification(DataClassification.INTERNAL);
        assertThat(internalModels).extracting(ApprovedModel::modelId)
                .contains("gpt-4o", "claude-3-5-sonnet", "azure/gpt-4o", "aws/claude-3-5-sonnet", "ollama/llama3");
    }

    @ParameterizedTest
    @CsvSource({
            "gpt-4o, PUBLIC, true",
            "gpt-4o, INTERNAL, true",
            "gpt-4o, CONFIDENTIAL, false",
            "gpt-4o, RESTRICTED, false",
            "azure/gpt-4o, CONFIDENTIAL, true",
            "azure/gpt-4o, RESTRICTED, false",
            "ollama/llama3, RESTRICTED, true",
            "deepseek-r1-local, RESTRICTED, true",
            "unknown-model, INTERNAL, false"
    })
    void checkCompliance_validatesCorrectly(String modelId, String classificationStr, boolean expectedApproved) {
        DataClassification classification = DataClassification.parse(classificationStr);
        ModelComplianceResult result = registry.checkCompliance(modelId, classification);
        assertThat(result.approved()).isEqualTo(expectedApproved);
    }

    @Test
    void metadataExtraction_extractsClassificationAndModel() {
        String content = """
                ---
                classification: CONFIDENTIAL
                model: azure/gpt-4o
                ---
                Analyze the following financial report...
                """;

        assertThat(registry.extractClassification(content)).contains(DataClassification.CONFIDENTIAL);
        assertThat(registry.extractModel(content)).contains("azure/gpt-4o");
    }

    @Test
    void validateContentCompliance_passesWhenCompliant() {
        String validContent = """
                ---
                classification: CONFIDENTIAL
                model: azure/gpt-4o
                ---
                Analyze document...
                """;

        registry.validateContentCompliance("test-item", validContent);
    }

    @Test
    void validateContentCompliance_throwsWhenViolating() {
        String violatingContent = """
                ---
                classification: RESTRICTED
                model: gpt-4o
                ---
                Secret code analysis...
                """;

        assertThatThrownBy(() -> registry.validateContentCompliance("secret-audit", violatingContent))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Model compliance violation in 'secret-audit'")
                .hasMessageContaining("zugelassen");
    }
}
