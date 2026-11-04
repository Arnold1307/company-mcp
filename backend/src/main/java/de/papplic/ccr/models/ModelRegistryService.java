package de.papplic.ccr.models;

import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Service managing corporate LLM model approvals and data classification compliance.
 */
@Service
public class ModelRegistryService {

    private final Map<String, ApprovedModel> models = new ConcurrentHashMap<>();

    public ModelRegistryService() {
        seedDefaultModels();
    }

    private void seedDefaultModels() {
        // RESTRICTED: On-Premise / Local air-gapped models
        register(new ApprovedModel(
                "ollama/llama3",
                "Ollama Llama 3",
                "Ollama (Local)",
                DataClassification.RESTRICTED,
                "ON_PREMISE_LOCAL",
                "Lokales On-Premise LLM ohne externen Datenabfluss, zugelassen bis RESTRICTED.",
                true
        ));
        register(new ApprovedModel(
                "deepseek-r1-local",
                "DeepSeek R1 (Local)",
                "Local Cluster",
                DataClassification.RESTRICTED,
                "ON_PREMISE_LOCAL",
                "Lokales Reasoning-Modell auf internem GPU-Cluster für streng vertrauliche Code- und Architekturanalysen.",
                true
        ));
        register(new ApprovedModel(
                "ollama/mistral",
                "Mistral 7B (Local)",
                "Ollama (Local)",
                DataClassification.RESTRICTED,
                "ON_PREMISE_LOCAL",
                "Lokales Open-Source-Modell für On-Premise Ausführung.",
                true
        ));

        // CONFIDENTIAL: Dedicated Enterprise Cloud with Zero Data Retention & EU Data Boundary
        register(new ApprovedModel(
                "azure/gpt-4o",
                "GPT-4o (Azure Enterprise)",
                "Azure OpenAI",
                DataClassification.CONFIDENTIAL,
                "ENTERPRISE_CLOUD",
                "Azure OpenAI Instanz mit Zero-Data-Retention und EU Data Boundary, freigegeben bis CONFIDENTIAL.",
                true
        ));
        register(new ApprovedModel(
                "aws/claude-3-5-sonnet",
                "Claude 3.5 Sonnet (AWS Bedrock EU)",
                "AWS Bedrock",
                DataClassification.CONFIDENTIAL,
                "ENTERPRISE_CLOUD",
                "AWS Bedrock in Region Frankfurt mit DPA und Verschlüsselung, freigegeben bis CONFIDENTIAL.",
                true
        ));

        // INTERNAL: Public Cloud APIs (standard tenant endpoints)
        register(new ApprovedModel(
                "gpt-4o",
                "GPT-4o (Public API)",
                "OpenAI",
                DataClassification.INTERNAL,
                "PUBLIC_CLOUD",
                "Direkte OpenAI Cloud API, nur für PUBLIC und unkritische INTERNAL Daten freigegeben.",
                true
        ));
        register(new ApprovedModel(
                "claude-3-5-sonnet",
                "Claude 3.5 Sonnet (Public API)",
                "Anthropic",
                DataClassification.INTERNAL,
                "PUBLIC_CLOUD",
                "Anthropic Cloud API, nur für PUBLIC und INTERNAL Daten freigegeben.",
                true
        ));
    }

    public void register(ApprovedModel model) {
        models.put(model.modelId().toLowerCase(Locale.ROOT), model);
    }

    public List<ApprovedModel> getAllApprovedModels() {
        return models.values().stream()
                .filter(ApprovedModel::active)
                .sorted(Comparator.comparing(ApprovedModel::maxClassification).reversed()
                        .thenComparing(ApprovedModel::modelId))
                .toList();
    }

    public List<ApprovedModel> getApprovedModelsForClassification(DataClassification classification) {
        if (classification == null) {
            return getAllApprovedModels();
        }
        return models.values().stream()
                .filter(ApprovedModel::active)
                .filter(m -> m.maxClassification().allows(classification))
                .sorted(Comparator.comparing(ApprovedModel::maxClassification).reversed()
                        .thenComparing(ApprovedModel::modelId))
                .toList();
    }

    public Optional<ApprovedModel> findModel(String modelId) {
        if (modelId == null || modelId.isBlank()) {
            return Optional.empty();
        }
        String normalized = modelId.trim().toLowerCase(Locale.ROOT);
        ApprovedModel exact = models.get(normalized);
        if (exact != null) {
            return Optional.of(exact);
        }
        return models.values().stream()
                .filter(m -> m.modelId().equalsIgnoreCase(normalized)
                        || m.displayName().equalsIgnoreCase(modelId.trim()))
                .findFirst();
    }

    public boolean isModelApproved(String modelId, DataClassification classification) {
        return findModel(modelId)
                .map(m -> m.allowsClassification(classification))
                .orElse(false);
    }

    public ModelComplianceResult checkCompliance(String modelId, DataClassification requiredClassification) {
        DataClassification targetClassification = requiredClassification != null ? requiredClassification : DataClassification.INTERNAL;
        Optional<ApprovedModel> modelOpt = findModel(modelId);
        if (modelOpt.isEmpty()) {
            return new ModelComplianceResult(
                    false,
                    modelId,
                    targetClassification,
                    null,
                    "Modell '" + modelId + "' ist im Unternehmens-Modellregister nicht registriert oder nicht freigegeben."
            );
        }
        ApprovedModel model = modelOpt.get();
        if (!model.active()) {
            return new ModelComplianceResult(
                    false,
                    model.modelId(),
                    targetClassification,
                    model.maxClassification(),
                    "Modell '" + model.modelId() + "' ist derzeit deaktiviert."
            );
        }
        if (!model.maxClassification().allows(targetClassification)) {
            return new ModelComplianceResult(
                    false,
                    model.modelId(),
                    targetClassification,
                    model.maxClassification(),
                    "Modell '" + model.modelId() + "' ist nur bis zur Datenklasse '" + model.maxClassification() +
                            "' zugelassen, angefordert ist jedoch '" + targetClassification + "'."
            );
        }
        return new ModelComplianceResult(
                true,
                model.modelId(),
                targetClassification,
                model.maxClassification(),
                "Modell '" + model.modelId() + "' ist für Datenklasse '" + targetClassification + "' freigegeben."
        );
    }

    private static final java.util.regex.Pattern CLASSIFICATION_PATTERN =
            java.util.regex.Pattern.compile("(?i)^[#\\s\\-*]*(?:data[-_]?)?classification\\s*[:=]\\s*[\"']?([a-zA-Z]+)[\"']?", java.util.regex.Pattern.MULTILINE);

    private static final java.util.regex.Pattern MODEL_PATTERN =
            java.util.regex.Pattern.compile("(?i)^[#\\s\\-*]*(?:target[-_]?)?model(?:[-_]?id)?\\s*[:=]\\s*[\"']?([a-zA-Z0-9_/.-]+)[\"']?", java.util.regex.Pattern.MULTILINE);

    public Optional<DataClassification> extractClassification(String content) {
        if (content == null || content.isBlank()) {
            return Optional.empty();
        }
        var matcher = CLASSIFICATION_PATTERN.matcher(content);
        if (matcher.find()) {
            try {
                return Optional.of(DataClassification.parse(matcher.group(1)));
            } catch (Exception ignored) {
            }
        }
        return Optional.empty();
    }

    public Optional<String> extractModel(String content) {
        if (content == null || content.isBlank()) {
            return Optional.empty();
        }
        var matcher = MODEL_PATTERN.matcher(content);
        if (matcher.find()) {
            return Optional.of(matcher.group(1).trim());
        }
        return Optional.empty();
    }

    public void validateContentCompliance(String itemName, String content) {
        if (content == null || content.isBlank()) {
            return;
        }
        Optional<String> modelOpt = extractModel(content);
        Optional<DataClassification> classOpt = extractClassification(content);

        if (modelOpt.isPresent()) {
            String model = modelOpt.get();
            DataClassification classification = classOpt.orElse(DataClassification.INTERNAL);
            ModelComplianceResult result = checkCompliance(model, classification);
            if (!result.approved()) {
                throw new IllegalArgumentException("Model compliance violation in '" + itemName + "': " + result.message());
            }
        }
    }
}
