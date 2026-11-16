package de.papplic.ccr.models;

import de.papplic.ccr.iam.TenantContext;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/**
 * Vergleichslog je Mandant (Tabelle {@code tpr_model_comparison}, RLS). Eine Zeile wird nur
 * gespeichert, wenn das Modell-Register das Modell für die Datenklasse freigibt. Es wird kein
 * Modell aufgerufen. Gespeichert werden nur Kennzahlen, kein Prompt, keine Eingabe und keine
 * Ausgabe.
 */
@Service
@RequiredArgsConstructor
public class ModelComparisonService {

    /** Obergrenze für eine Abfrage, damit die Antwort begrenzt bleibt. */
    public static final int LIST_LIMIT = 500;

    /**
     * Last timestamp handed out in this JVM. Clock resolution can return the same instant for two
     * records, and list() orders by timestamp, so timestamps must strictly increase to keep the
     * insertion order deterministic.
     */
    private final AtomicReference<Instant> lastRecordedAt = new AtomicReference<>(Instant.EPOCH);

    private Instant nextRecordedAt() {
        return lastRecordedAt.updateAndGet(previous -> {
            Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
            return now.isAfter(previous) ? now : previous.plus(1, ChronoUnit.MICROS);
        });
    }

    private static final Pattern DATASET_VERSION = Pattern.compile("^[A-Za-z0-9._+/-]{1,80}$");
    private static final Pattern SKILL_HASH = Pattern.compile("^[a-f0-9]{64}$");
    private static final int MAX_MODEL_VERSION_LENGTH = 80;

    private final ModelRegistryService modelRegistryService;
    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;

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

        // Microseconds match PostgreSQL timestamptz precision, so a read-back equals the stored value.
        ModelComparison stored = new ModelComparison(
                UUID.randomUUID(),
                normalizedModelId,
                modelVersion,
                classification,
                datasetVersion,
                skillHash,
                qualityScore,
                costEur,
                nextRecordedAt());

        transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            entityManager.createNativeQuery("""
                            INSERT INTO tpr_model_comparison
                                (id, tenant_id, model_id, model_version, data_classification, dataset_version,
                                 skill_hash, quality_score, cost_eur, recorded_at)
                            VALUES (:id, :tenantId, :modelId, :modelVersion, :classification, :datasetVersion,
                                    :skillHash, :quality, :cost, :recordedAt)
                            """)
                    .setParameter("id", stored.id())
                    .setParameter("tenantId", tenantId)
                    .setParameter("modelId", stored.modelId())
                    .setParameter("modelVersion", stored.modelVersion())
                    .setParameter("classification", classification.name())
                    .setParameter("datasetVersion", stored.datasetVersion())
                    .setParameter("skillHash", stored.skillHash())
                    .setParameter("quality", stored.qualityScore())
                    .setParameter("cost", stored.costEur())
                    .setParameter("recordedAt", java.sql.Timestamp.from(stored.recordedAt()))
                    .executeUpdate();
            return null;
        });
        return stored;
    }

    /** Einträge des Mandanten in Aufnahmereihenfolge, höchstens {@link #LIST_LIMIT}. */
    public List<ModelComparison> list(UUID tenantId) {
        if (tenantId == null) {
            return List.of();
        }
        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            @SuppressWarnings("unchecked")
            List<Object[]> rows = entityManager.createNativeQuery("""
                            SELECT id, model_id, model_version, data_classification, dataset_version,
                                   skill_hash, quality_score, cost_eur, recorded_at
                            FROM tpr_model_comparison
                            ORDER BY recorded_at ASC, id ASC
                            LIMIT :limit
                            """)
                    .setParameter("limit", LIST_LIMIT)
                    .getResultList();
            List<ModelComparison> result = new ArrayList<>(rows.size());
            for (Object[] r : rows) {
                result.add(new ModelComparison(
                        r[0] instanceof UUID u ? u : UUID.fromString(r[0].toString()),
                        (String) r[1],
                        (String) r[2],
                        DataClassification.valueOf((String) r[3]),
                        (String) r[4],
                        (String) r[5],
                        ((Number) r[6]).doubleValue(),
                        ((Number) r[7]).doubleValue(),
                        instant(r[8])));
            }
            return result;
        });
    }

    private static Instant instant(Object value) {
        if (value instanceof Timestamp ts) {
            return ts.toInstant();
        }
        if (value instanceof OffsetDateTime odt) {
            return odt.toInstant();
        }
        if (value instanceof Instant i) {
            return i;
        }
        throw new IllegalStateException("Unexpected timestamp type: " + value);
    }
}
