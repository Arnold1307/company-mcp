package de.papplic.ccr.search;

import de.papplic.ccr.iam.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Hybrid search over published item versions: pgvector cosine similarity plus
 * PostgreSQL full-text search, merged and de-duplicated by version id.
 *
 * <h2>Tenant isolation</h2>
 * Every query runs inside a transaction that first activates the RLS tenant
 * context, so {@code tpr_item} / {@code tpr_item_version} rows belonging to
 * other tenants are invisible at the database level -- the SQL below does not
 * (and must not) carry a {@code tenant_id} predicate of its own.
 *
 * <h2>Degradation</h2>
 * The vector leg is skipped whenever pgvector is unavailable ({@link VectorSupport})
 * or no query embedding could be produced ({@link EmbeddingService}). Results
 * are then full-text only, which keeps search functional without an embedding
 * provider.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SemanticSearchService {

    private static final int SNIPPET_LENGTH = 200;
    private static final int MAX_LIMIT = 100;

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final EmbeddingService embeddingService;
    private final VectorSupport vectorSupport;

    /**
     * @param query     free-text query; blank yields an empty result
     * @param tenantId  tenant whose RLS context is activated for the query
     * @param projectId optional project scope -- when set, PROJECT-scoped items
     *                  of other projects are excluded (TENANT/USER items remain)
     * @param limit     maximum number of merged hits (clamped to 1..100)
     */
    public List<SearchResult> search(String query, UUID tenantId, UUID projectId, int limit) {
        if (query == null || query.isBlank() || tenantId == null) {
            return List.of();
        }
        int effectiveLimit = Math.min(Math.max(limit, 1), MAX_LIMIT);
        String trimmed = query.trim();

        // Generated outside the transaction: it is a remote HTTP call and must
        // not hold a database connection open.
        float[] queryVector = vectorSupport.isAvailable() ? embeddingService.generateEmbedding(trimmed) : null;

        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);

            // Vector hits first so they win on de-duplication (higher-quality signal).
            Map<UUID, SearchResult> merged = new LinkedHashMap<>();
            if (queryVector != null) {
                for (SearchResult hit : vectorSearch(queryVector, projectId, effectiveLimit)) {
                    merged.putIfAbsent(hit.versionId(), hit);
                }
            }
            for (SearchResult hit : ftsSearch(trimmed, projectId, effectiveLimit)) {
                merged.putIfAbsent(hit.versionId(), hit);
            }

            return merged.values().stream()
                    .sorted((a, b) -> Double.compare(b.score(), a.score()))
                    .limit(effectiveLimit)
                    .toList();
        });
    }

    private List<SearchResult> vectorSearch(float[] queryVector, UUID projectId, int limit) {
        String sql = """
                SELECT v.item_id, v.id, i.name,
                       1 - (v.embedding <=> CAST(:vec AS vector)) AS score,
                       left(v.content, :snippetLength) AS snippet
                FROM tpr_item_version v
                JOIN tpr_item i ON i.id = v.item_id
                WHERE v.embedding IS NOT NULL
                  AND v.lifecycle = 'PUBLISHED'
                """
                + projectPredicate(projectId)
                + """
                ORDER BY v.embedding <=> CAST(:vec AS vector)
                LIMIT :maxRows
                """;

        Query q = entityManager.createNativeQuery(sql)
                .setParameter("vec", EmbeddingService.toVectorLiteral(queryVector))
                .setParameter("snippetLength", SNIPPET_LENGTH)
                .setParameter("maxRows", limit);
        bindProject(q, projectId);
        return mapRows(q);
    }

    private List<SearchResult> ftsSearch(String query, UUID projectId, int limit) {
        String sql = """
                SELECT v.item_id, v.id, i.name,
                       ts_rank(v.content_fts, plainto_tsquery('german', :q)) AS score,
                       left(v.content, :snippetLength) AS snippet
                FROM tpr_item_version v
                JOIN tpr_item i ON i.id = v.item_id
                WHERE v.lifecycle = 'PUBLISHED'
                  AND v.content_fts @@ plainto_tsquery('german', :q)
                """
                + projectPredicate(projectId)
                + """
                ORDER BY score DESC
                LIMIT :maxRows
                """;

        Query q = entityManager.createNativeQuery(sql)
                .setParameter("q", query)
                .setParameter("snippetLength", SNIPPET_LENGTH)
                .setParameter("maxRows", limit);
        bindProject(q, projectId);
        return mapRows(q);
    }

    private String projectPredicate(UUID projectId) {
        return projectId == null
                ? ""
                : "  AND (i.scope_type <> 'PROJECT' OR i.scope_id = :projectId)\n";
    }

    private void bindProject(Query q, UUID projectId) {
        if (projectId != null) {
            q.setParameter("projectId", projectId);
        }
    }

    @SuppressWarnings("unchecked")
    private List<SearchResult> mapRows(Query query) {
        List<Object[]> rows = query.getResultList();
        List<SearchResult> results = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            results.add(new SearchResult(
                    (UUID) row[0],
                    (UUID) row[1],
                    (String) row[2],
                    row[3] == null ? 0d : ((Number) row[3]).doubleValue(),
                    (String) row[4]));
        }
        return results;
    }
}
