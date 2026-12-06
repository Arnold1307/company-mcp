package de.papplic.ccr.models;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Modell-Register gegen die Datenbank. Der Seed-Mandant {@code papplic} hat die Startfreigaben
 * aus V14. Ein fremder Mandant sieht diese Freigaben nicht.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ModelRegistryTest extends BaseIntegrationTest {

    private static final UUID TENANT = TestSeeds.TENANT_PAPPLIC;

    @Autowired
    private ModelRegistryService registry;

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
        List<ApprovedModel> all = registry.getAllApprovedModels(TENANT);
        assertThat(all).isNotEmpty();
        assertThat(all).extracting(ApprovedModel::modelId)
                .contains("ollama/llama3", "deepseek-r1-local", "azure/gpt-4o", "aws/claude-3-5-sonnet", "gpt-4o", "claude-3-5-sonnet");
    }

    @Test
    void getApprovedModelsForRestricted_returnsOnlyRestrictedModels() {
        List<ApprovedModel> restrictedModels = registry.getApprovedModelsForClassification(TENANT, DataClassification.RESTRICTED);
        assertThat(restrictedModels).extracting(ApprovedModel::modelId)
                .contains("ollama/llama3", "deepseek-r1-local", "ollama/mistral")
                .doesNotContain("azure/gpt-4o", "aws/claude-3-5-sonnet", "gpt-4o", "claude-3-5-sonnet");
    }

    @Test
    void getApprovedModelsForConfidential_includesRestrictedAndConfidential() {
        List<ApprovedModel> confidentialModels = registry.getApprovedModelsForClassification(TENANT, DataClassification.CONFIDENTIAL);
        assertThat(confidentialModels).extracting(ApprovedModel::modelId)
                .contains("azure/gpt-4o", "aws/claude-3-5-sonnet", "ollama/llama3", "deepseek-r1-local")
                .doesNotContain("gpt-4o", "claude-3-5-sonnet");
    }

    @Test
    void getApprovedModelsForInternal_includesInternalAndHigher() {
        List<ApprovedModel> internalModels = registry.getApprovedModelsForClassification(TENANT, DataClassification.INTERNAL);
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
        ModelComplianceResult result = registry.checkCompliance(TENANT, modelId, classification);
        assertThat(result.approved()).isEqualTo(expectedApproved);
    }

    @Test
    void unknownTenant_seesNoApprovals_failClosed() {
        UUID otherTenant = UUID.fromString("a1a1a1a1-0000-4000-8000-0000000000ff");
        assertThat(registry.getAllApprovedModels(otherTenant)).isEmpty();
        assertThat(registry.checkCompliance(otherTenant, "gpt-4o", DataClassification.PUBLIC).approved()).isFalse();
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
    void extractClassification_unknownValueFailsClosedToRestricted() {
        // A typo or an unlisted label must not silently fall back to INTERNAL.
        String content = """
                ---
                classification: geheim
                model: azure/gpt-4o
                ---
                Vertrauliche Analyse...
                """;

        assertThat(registry.extractClassification(content)).contains(DataClassification.RESTRICTED);
    }

    @Test
    void extractClassification_readsJsonToolDefinitionAndFailsClosedOnUnknown() {
        String validTool = "{\"name\":\"security-scanner\",\"classification\":\"INTERNAL\",\"description\":\"Scans code\"}";
        String unknownTool = "{\"name\":\"secret-scanner\",\"classification\":\"streng-geheim\"}";

        assertThat(registry.extractClassification(validTool)).contains(DataClassification.INTERNAL);
        assertThat(registry.extractClassification(unknownTool)).contains(DataClassification.RESTRICTED);
    }

    @Test
    void checkCompliance_nullClassificationFailsClosedToRestricted() {
        ModelComplianceResult cloudResult = registry.checkCompliance(TENANT, "gpt-4o", null);
        assertThat(cloudResult.approved()).isFalse();
        assertThat(cloudResult.requestedClassification()).isEqualTo(DataClassification.RESTRICTED);

        ModelComplianceResult localResult = registry.checkCompliance(TENANT, "ollama/llama3", null);
        assertThat(localResult.approved()).isTrue();
        assertThat(localResult.requestedClassification()).isEqualTo(DataClassification.RESTRICTED);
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

        registry.validateContentCompliance(TENANT, "test-item", validContent);
    }

    @Test
    void validateContentCompliance_missingClassificationWithModel_isTreatedAsRestricted() {
        // gpt-4o is approved up to INTERNAL only. Without a label the content must not
        // silently count as INTERNAL; it fails closed as RESTRICTED.
        String unlabeledContent = """
                ---
                model: gpt-4o
                ---
                Analyse ohne Klassifikation...
                """;

        assertThatThrownBy(() -> registry.validateContentCompliance(TENANT, "unlabeled", unlabeledContent))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Model compliance violation in 'unlabeled'");
    }

    @Test
    void validateContentCompliance_missingClassificationWithLocalModel_passes() {
        String unlabeledLocal = """
                ---
                model: ollama/llama3
                ---
                Lokale Analyse ohne Klassifikation...
                """;

        registry.validateContentCompliance(TENANT, "unlabeled-local", unlabeledLocal);
    }

    @Test
    void validateContentCompliance_withoutModel_isNotChecked() {
        registry.validateContentCompliance(TENANT, "plain", "Nur Text ohne Frontmatter.");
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

        assertThatThrownBy(() -> registry.validateContentCompliance(TENANT, "secret-audit", violatingContent))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Model compliance violation in 'secret-audit'")
                .hasMessageContaining("zugelassen");
    }
}
