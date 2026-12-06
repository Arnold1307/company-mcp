package de.papplic.ccr.models;

import de.papplic.ccr.iam.TenantContext;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Mandantenspezifisches Modell-Register. Freigaben stehen in {@code tpr_model_approval}
 * und sind per RLS vom Mandanten getrennt. Ein Modell ohne Eintrag gilt als nicht
 * freigegeben (fail-closed).
 */
@Service
@RequiredArgsConstructor
public class ModelRegistryService {

    private static final Comparator<ApprovedModel> ORDER =
            Comparator.comparing(ApprovedModel::maxClassification).reversed()
                    .thenComparing(ApprovedModel::modelId);

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher events;

    /** Alle Einträge des Mandanten, auch deaktivierte (für die Pflege). */
    public List<ApprovedModel> listAll(UUID tenantId) {
        return loadAll(tenantId).stream().sorted(ORDER).toList();
    }

    public List<ApprovedModel> getAllApprovedModels(UUID tenantId) {
        return loadAll(tenantId).stream()
                .filter(ApprovedModel::active)
                .sorted(ORDER)
                .toList();
    }

    public List<ApprovedModel> getApprovedModelsForClassification(UUID tenantId, DataClassification classification) {
        if (classification == null) {
            return getAllApprovedModels(tenantId);
        }
        return loadAll(tenantId).stream()
                .filter(ApprovedModel::active)
                .filter(m -> m.maxClassification().allows(classification))
                .sorted(ORDER)
                .toList();
    }

    public Optional<ApprovedModel> findModel(UUID tenantId, String modelId) {
        if (modelId == null || modelId.isBlank()) {
            return Optional.empty();
        }
        String normalized = modelId.trim().toLowerCase(Locale.ROOT);
        List<ApprovedModel> all = loadAll(tenantId);
        return all.stream().filter(m -> m.modelId().equals(normalized)).findFirst()
                .or(() -> all.stream()
                        .filter(m -> m.displayName().equalsIgnoreCase(modelId.trim()))
                        .findFirst());
    }

    public ModelComplianceResult checkCompliance(UUID tenantId, String modelId, DataClassification requiredClassification) {
        DataClassification target = requiredClassification != null ? requiredClassification : DataClassification.RESTRICTED;
        Optional<ApprovedModel> modelOpt = findModel(tenantId, modelId);
        if (modelOpt.isEmpty()) {
            return new ModelComplianceResult(
                    false,
                    modelId,
                    target,
                    null,
                    "Modell '" + modelId + "' ist im Unternehmens-Modellregister nicht registriert oder nicht freigegeben."
            );
        }
        ApprovedModel model = modelOpt.get();
        if (!model.active()) {
            return new ModelComplianceResult(
                    false,
                    model.modelId(),
                    target,
                    model.maxClassification(),
                    "Modell '" + model.modelId() + "' ist derzeit deaktiviert."
            );
        }
        if (!model.maxClassification().allows(target)) {
            return new ModelComplianceResult(
                    false,
                    model.modelId(),
                    target,
                    model.maxClassification(),
                    "Modell '" + model.modelId() + "' ist nur bis zur Datenklasse '" + model.maxClassification() +
                            "' zugelassen, angefordert ist jedoch '" + target + "'."
            );
        }
        return new ModelComplianceResult(
                true,
                model.modelId(),
                target,
                model.maxClassification(),
                "Modell '" + model.modelId() + "' ist für Datenklasse '" + target + "' freigegeben."
        );
    }

    /** Legt einen Eintrag an oder ändert ihn (Upsert je Mandant und Modell-ID). */
    public ApprovedModel save(UUID tenantId, ApprovedModel model) {
        String id = model.modelId().trim().toLowerCase(Locale.ROOT);
        transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            entityManager.createNativeQuery("""
                            INSERT INTO tpr_model_approval
                                (tenant_id, model_id, display_name, provider, max_classification,
                                 hosting_type, description, active, updated_at)
                            VALUES (:tenantId, :modelId, :displayName, :provider, :maxClass,
                                    :hosting, :description, :active, now())
                            ON CONFLICT (tenant_id, model_id) DO UPDATE SET
                                display_name = EXCLUDED.display_name,
                                provider = EXCLUDED.provider,
                                max_classification = EXCLUDED.max_classification,
                                hosting_type = EXCLUDED.hosting_type,
                                description = EXCLUDED.description,
                                active = EXCLUDED.active,
                                updated_at = now()
                            """)
                    .setParameter("tenantId", tenantId)
                    .setParameter("modelId", id)
                    .setParameter("displayName", model.displayName())
                    .setParameter("provider", model.provider())
                    .setParameter("maxClass", model.maxClassification().name())
                    .setParameter("hosting", model.hostingType())
                    .setParameter("description", model.description() == null ? "" : model.description())
                    .setParameter("active", model.active())
                    .executeUpdate();
            // Alle Instanzen leeren ihre Alias-Auflösungen; die Benachrichtigung gilt erst mit dem Commit.
            entityManager.createNativeQuery("SELECT pg_notify(:kanal, :nutzlast)")
                    .setParameter("kanal", "gateway_freigaben")
                    .setParameter("nutzlast", tenantId + ":" + id)
                    .getSingleResult();
            return null;
        });
        // Erst nach dem Commit veröffentlichen, damit Zwischenspeicher den neuen Stand neu laden.
        events.publishEvent(new ModelFreigabeGeaendertEvent(tenantId, id));
        return new ApprovedModel(id, model.displayName(), model.provider(), model.maxClassification(),
                model.hostingType(), model.description() == null ? "" : model.description(), model.active());
    }

    private static final Pattern CLASSIFICATION_PATTERN =
            Pattern.compile("(?i)^[#\\s\\-*]*(?:data[-_]?)?classification\\s*[:=]\\s*[\"']?([a-zA-Z]+)[\"']?", Pattern.MULTILINE);

    private static final Pattern JSON_CLASSIFICATION_PATTERN =
            Pattern.compile("(?i)\"(?:data[-_]?)?classification\"\\s*:\\s*\"([a-zA-Z-]+)\"");

    private static final Pattern MODEL_PATTERN =
            Pattern.compile("(?i)^[#\\s\\-*]*(?:target[-_]?)?model(?:[-_]?id)?\\s*[:=]\\s*[\"']?([a-zA-Z0-9_/.-]+)[\"']?", Pattern.MULTILINE);

    public Optional<DataClassification> extractClassification(String content) {
        if (content == null || content.isBlank()) {
            return Optional.empty();
        }
        var matcher = CLASSIFICATION_PATTERN.matcher(content);
        if (matcher.find()) {
            return parseOrFailClosed(matcher.group(1));
        }
        var jsonMatcher = JSON_CLASSIFICATION_PATTERN.matcher(content);
        if (jsonMatcher.find()) {
            return parseOrFailClosed(jsonMatcher.group(1));
        }
        return Optional.empty();
    }

    private Optional<DataClassification> parseOrFailClosed(String raw) {
        try {
            return Optional.of(DataClassification.parse(raw));
        } catch (IllegalArgumentException unknownLabel) {
            // Fail closed: an unrecognised label is treated as the most restrictive class.
            return Optional.of(DataClassification.RESTRICTED);
        }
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

    public void validateContentCompliance(UUID tenantId, String itemName, String content) {
        if (content == null || content.isBlank()) {
            return;
        }
        Optional<String> modelOpt = extractModel(content);
        Optional<DataClassification> classOpt = extractClassification(content);

        if (modelOpt.isPresent()) {
            String model = modelOpt.get();
            // Fail closed: content that names a model but carries no classification label is
            // treated as RESTRICTED, so only models approved for the strictest class may run it.
            DataClassification classification = classOpt.orElse(DataClassification.RESTRICTED);
            ModelComplianceResult result = checkCompliance(tenantId, model, classification);
            if (!result.approved()) {
                throw new IllegalArgumentException("Model compliance violation in '" + itemName + "': " + result.message());
            }
        }
    }

    private List<ApprovedModel> loadAll(UUID tenantId) {
        if (tenantId == null) {
            return List.of();
        }
        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            @SuppressWarnings("unchecked")
            List<Object[]> rows = entityManager.createNativeQuery("""
                            SELECT model_id, display_name, provider, max_classification,
                                   hosting_type, description, active
                            FROM tpr_model_approval
                            """)
                    .getResultList();
            return rows.stream()
                    .map(r -> new ApprovedModel(
                            (String) r[0],
                            (String) r[1],
                            (String) r[2],
                            DataClassification.valueOf((String) r[3]),
                            (String) r[4],
                            (String) r[5],
                            (Boolean) r[6]))
                    .toList();
        });
    }
}
