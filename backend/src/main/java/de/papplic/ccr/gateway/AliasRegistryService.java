package de.papplic.ccr.gateway;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import de.papplic.ccr.models.ModelFreigabeGeaendertEvent;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.models.ApprovedModel;
import de.papplic.ccr.models.DataClassification;
import de.papplic.ccr.models.ModelRegistryService;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Resolves WS-03 model aliases for a tenant and data class against {@code tpr_model_alias}
 * and checks {@code tpr_provider_allowance}.
 */
@Service
@RequiredArgsConstructor
public class AliasRegistryService {

    private record CacheKey(UUID tenantId, String alias, DataClassification classification) {}

    private final Cache<CacheKey, AliasResolution> resolutionCache = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofSeconds(30))
            .maximumSize(10_000)
            .build();

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final ModelRegistryService modelRegistryService;
    private final ModelChangedPublisher modelChangedPublisher;

    public AliasResolution resolve(UUID tenantId, String alias, DataClassification dataClass) {
        if (tenantId == null) {
            throw new UnknownAliasException(alias == null ? "" : alias);
        }
        if (alias == null || alias.isBlank()) {
            throw new UnknownAliasException("");
        }
        DataClassification classification = dataClass != null ? dataClass : DataClassification.CONFIDENTIAL;
        String normalizedAlias = alias.trim().toLowerCase(Locale.ROOT);
        CacheKey key = new CacheKey(tenantId, normalizedAlias, classification);
        AliasResolution cached = resolutionCache.getIfPresent(key);
        if (cached != null) {
            return cached;
        }

        ModelAlias mapping = loadAlias(tenantId, normalizedAlias, classification)
                .orElseThrow(() -> new UnknownAliasException(normalizedAlias));

        ApprovedModel model = modelRegistryService.findModel(tenantId, mapping.modelId())
                .filter(ApprovedModel::active)
                .orElseThrow(() -> new UnknownAliasException(normalizedAlias));

        if (!model.maxClassification().allows(classification)) {
            throw new DataClassNotAllowedException(normalizedAlias, model.provider());
        }
        if (!isProviderAllowed(tenantId, classification, model.provider())) {
            throw new DataClassNotAllowedException(normalizedAlias, model.provider());
        }

        ApprovedModel fallback = null;
        if (mapping.fallbackModelId() != null && !mapping.fallbackModelId().isBlank()) {
            fallback = modelRegistryService.findModel(tenantId, mapping.fallbackModelId())
                    .filter(ApprovedModel::active)
                    .filter(m -> m.maxClassification().allows(classification))
                    .filter(m -> isProviderAllowed(tenantId, classification, m.provider()))
                    .orElse(null);
        }

        AliasResolution resolved = new AliasResolution(normalizedAlias, classification, model, fallback, mapping.timeoutMs());
        resolutionCache.put(key, resolved);
        return resolved;
    }

    /**
     * Eine geänderte Modellfreigabe macht Alias-Auflösungen ungültig. Der Cache ist pro Instanz,
     * deshalb wirkt das nur hier; andere Instanzen laufen bis zum Ablauf der 30 s.
     */
    @EventListener
    public void onModelFreigabeGeaendert(ModelFreigabeGeaendertEvent event) {
        leereCache();
    }

    /** Leert den Auflösungs-Cache dieser Instanz (durch Modell- oder Alias-Änderungen anderer Instanzen). */
    public void leereCache() {
        resolutionCache.invalidateAll();
    }

    /** Distinct alias names for a tenant (OpenAI {@code /models} listing). */
    public List<String> listAliasNames(UUID tenantId) {
        if (tenantId == null) {
            return List.of();
        }
        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            @SuppressWarnings("unchecked")
            List<String> rows = entityManager.createNativeQuery("""
                            SELECT DISTINCT alias FROM tpr_model_alias
                            ORDER BY alias
                            """)
                    .getResultList();
            return List.copyOf(rows);
        });
    }

    /**
     * Points an existing or new alias at {@code newModelId}, keeping fallback and timeout.
     * A changed model id emits {@code model.changed}.
     */
    public ModelAlias retarget(UUID tenantId, String alias, DataClassification dataClass, String newModelId) {
        String normalized = alias.trim().toLowerCase(Locale.ROOT);
        ModelAlias current = loadAlias(tenantId, normalized, dataClass).orElse(null);
        int timeout = current == null ? 60_000 : current.timeoutMs();
        String fallback = current == null ? null : current.fallbackModelId();
        return saveAlias(tenantId, new ModelAlias(normalized, dataClass, newModelId, fallback, timeout));
    }

    /** Upsert alias mapping (used by admin APIs and tests). */
    public ModelAlias saveAlias(UUID tenantId, ModelAlias alias) {
        String normalized = alias.alias().trim().toLowerCase(Locale.ROOT);
        String modelId = alias.modelId().trim().toLowerCase(Locale.ROOT);
        String fallback = blankToNull(alias.fallbackModelId());
        Map<String, Object> emitted = transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            Optional<ModelAlias> previous = loadAlias(tenantId, normalized, alias.dataClassification());
            entityManager.createNativeQuery("""
                            INSERT INTO tpr_model_alias
                                (tenant_id, alias, data_classification, model_id, fallback_model_id, timeout_ms)
                            VALUES (:tenantId, :alias, :dataClass, :modelId, :fallback, :timeoutMs)
                            ON CONFLICT (tenant_id, alias, data_classification) DO UPDATE SET
                                model_id = EXCLUDED.model_id,
                                fallback_model_id = EXCLUDED.fallback_model_id,
                                timeout_ms = EXCLUDED.timeout_ms
                            """)
                    .setParameter("tenantId", tenantId)
                    .setParameter("alias", normalized)
                    .setParameter("dataClass", alias.dataClassification().name())
                    .setParameter("modelId", modelId)
                    .setParameter("fallback", fallback)
                    .setParameter("timeoutMs", alias.timeoutMs())
                    .executeUpdate();
            entityManager.createNativeQuery("SELECT pg_notify(:kanal, :nutzlast)")
                    .setParameter("kanal", CacheInvalidierung.KANAL)
                    .setParameter("nutzlast", tenantId + ":" + normalized)
                    .getSingleResult();
            if (previous.isPresent() && !previous.get().modelId().equals(modelId)) {
                return modelChangedPublisher.persist(
                        tenantId,
                        normalized,
                        alias.dataClassification().name(),
                        previous.get().modelId(),
                        modelId);
            }
            return null;
        });
        resolutionCache.invalidate(new CacheKey(tenantId, normalized, alias.dataClassification()));
        if (emitted != null) {
            modelChangedPublisher.remember(emitted);
        }
        return new ModelAlias(normalized, alias.dataClassification(), modelId, fallback, alias.timeoutMs());
    }

    private Optional<ModelAlias> loadAlias(UUID tenantId, String alias, DataClassification classification) {
        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            @SuppressWarnings("unchecked")
            var rows = entityManager.createNativeQuery("""
                            SELECT alias, data_classification, model_id, fallback_model_id, timeout_ms
                            FROM tpr_model_alias
                            WHERE alias = :alias AND data_classification = :dataClass
                            """)
                    .setParameter("alias", alias)
                    .setParameter("dataClass", classification.name())
                    .getResultList();
            if (rows.isEmpty()) {
                return Optional.<ModelAlias>empty();
            }
            Object[] row = (Object[]) rows.getFirst();
            return Optional.of(new ModelAlias(
                    (String) row[0],
                    DataClassification.valueOf((String) row[1]),
                    (String) row[2],
                    (String) row[3],
                    ((Number) row[4]).intValue()));
        });
    }

    private boolean isProviderAllowed(UUID tenantId, DataClassification classification, String provider) {
        if (provider == null || provider.isBlank()) {
            return false;
        }
        Boolean allowed = transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            Number count = (Number) entityManager.createNativeQuery("""
                            SELECT COUNT(*) FROM tpr_provider_allowance
                            WHERE data_classification = :dataClass AND provider = :provider
                            """)
                    .setParameter("dataClass", classification.name())
                    .setParameter("provider", provider)
                    .getSingleResult();
            return count.longValue() > 0;
        });
        return Boolean.TRUE.equals(allowed);
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }
}
