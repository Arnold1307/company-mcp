package de.papplic.ccr.models;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

/**
 * In-memory comparison log. A row is stored only after the model registry approves the
 * model for the data class. No model is called. The log does not survive a restart.
 */
@Service
public class ModelComparisonService {

    private static final Pattern DATASET_VERSION = Pattern.compile("^[A-Za-z0-9._+/-]{1,80}$");
    private static final Pattern SKILL_HASH = Pattern.compile("^[a-f0-9]{64}$");
    private static final int MAX_MODEL_VERSION_LENGTH = 80;

    private final ModelRegistryService modelRegistryService;
    private final List<ModelComparison> comparisons = new CopyOnWriteArrayList<>();

    public ModelComparisonService(ModelRegistryService modelRegistryService) {
        this.modelRegistryService = Objects.requireNonNull(modelRegistryService);
    }

    public ModelComparison record(
            UUID tenantId,
            String modelId,
            String modelVersion,
            String dataClassification,
            String datasetVersion,
            String skillHash,
            double qualityScore,
            double costEur) {
        if (tenantId == null) {
            throw new IllegalArgumentException("tenantId is required");
        }
        if (modelId == null || modelId.isBlank()) {
            throw new IllegalArgumentException("modelId must not be blank");
        }
        if (modelVersion != null && modelVersion.length() > MAX_MODEL_VERSION_LENGTH) {
            throw new IllegalArgumentException("modelVersion must be at most 80 characters");
        }
        if (datasetVersion == null || !DATASET_VERSION.matcher(datasetVersion).matches()) {
            throw new IllegalArgumentException("datasetVersion must match ^[A-Za-z0-9._+/-]{1,80}$");
        }
        if (skillHash == null || !SKILL_HASH.matcher(skillHash).matches()) {
            throw new IllegalArgumentException("skillHash must match ^[a-f0-9]{64}$");
        }
        if (!Double.isFinite(qualityScore) || qualityScore < 0.0 || qualityScore > 1.0) {
            throw new IllegalArgumentException("qualityScore must be from 0.0 through 1.0 inclusive");
        }
        if (!Double.isFinite(costEur) || costEur < 0.0) {
            throw new IllegalArgumentException("costEur must be >= 0");
        }

        String normalizedModelId = modelId.trim();
        DataClassification classification = DataClassification.parse(dataClassification);
        ModelComplianceResult compliance = modelRegistryService.checkCompliance(tenantId, normalizedModelId, classification);
        if (!compliance.approved()) {
            throw new IllegalArgumentException(compliance.message());
        }

        ModelComparison stored = new ModelComparison(
                UUID.randomUUID(),
                normalizedModelId,
                modelVersion,
                classification,
                datasetVersion,
                skillHash,
                qualityScore,
                costEur,
                Instant.now());
        comparisons.add(stored);
        return stored;
    }

    public List<ModelComparison> list() {
        return List.copyOf(comparisons);
    }
}
