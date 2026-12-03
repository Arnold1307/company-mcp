package de.papplic.ccr.skillcatalog;

import de.papplic.ccr.ai.AiModels.Embedding;
import de.papplic.ccr.ai.EmbeddingGateway;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.search.VectorSupport;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SearchIndexStatusDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@Component
@RequiredArgsConstructor
@Slf4j
public class SemanticEmbeddingIndexer {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final EmbeddingGateway embeddings;
    private final VectorSupport vectorSupport;
    private final ObjectMapper objectMapper;

    public int indexVersion(UUID tenantId, UUID versionId) {
        Optional<String> textOpt = tenantTx.run(tenantId, () -> jdbc.sql("""
                        select sv.title || ' ' || sv.description || ' ' || sv.content_markdown
                        from skill_version sv where sv.id = ? and sv.state = 'PUBLISHED'""")
                .param(versionId).query(String.class).optional());
        if (textOpt.isEmpty()) return 0;
        Optional<Embedding> embOpt = embeddings.embed(tenantId, textOpt.get());
        if (embOpt.isEmpty()) return 0;

        Embedding emb = embOpt.get();
        String json = objectMapper.writeValueAsString(emb.vector());
        boolean hasPgVector = vectorSupport.isAvailable();
        String vecLiteral = hasPgVector ? vectorLiteral(emb.vector()) : null;

        tenantTx.runVoid(tenantId, () -> {
            jdbc.sql("""
                            insert into skill_embedding (tenant_id, version_id, model_key, dimensions, embedding_json, created_at)
                            values (?, ?, ?, ?, cast(? as jsonb), ?)
                            on conflict (version_id, model_key) do update set
                                dimensions = excluded.dimensions,
                                embedding_json = excluded.embedding_json,
                                created_at = excluded.created_at""")
                    .params(tenantId, versionId, emb.modelKey(), emb.vector().length, json, Timestamp.from(Instant.now()))
                    .update();
            if (hasPgVector && vecLiteral != null) {
                jdbc.sql("update skill_embedding set embedding = cast(? as vector) where version_id = ? and model_key = ?")
                        .params(vecLiteral, versionId, emb.modelKey()).update();
            }
        });
        return 1;
    }

    public int reindexAll(UUID tenantId) {
        List<UUID> versionIds = tenantTx.run(tenantId, () ->
                jdbc.sql("select id from skill_version where state = 'PUBLISHED'").query(UUID.class).list());
        int indexed = 0;
        for (UUID vid : versionIds) {
            try {
                indexed += indexVersion(tenantId, vid);
            } catch (RuntimeException ex) {
                log.warn("Embedding indexing skipped for {}: {}", vid, ex.getMessage());
            }
        }
        return indexed;
    }

    public SearchIndexStatusDto status(UUID tenantId) {
        String mk = embeddings.activeModelKey(tenantId);
        return tenantTx.run(tenantId, () -> {
            long total = jdbc.sql("select count(*) from skill_version where state = 'PUBLISHED'")
                    .query(Long.class).single();
            long indexed = jdbc.sql("""
                            select count(*) from skill_embedding se
                            join skill_version sv on sv.id = se.version_id
                            where sv.state = 'PUBLISHED' and se.model_key = ?""")
                    .param(mk).query(Long.class).single();
            return new SearchIndexStatusDto(mk, total, indexed);
        });
    }

    public LinkedHashMap<UUID, Double> nearestSkills(UUID tenantId, String query, int limit) {
        LinkedHashMap<UUID, Double> out = new LinkedHashMap<>();
        Optional<Embedding> qEmb = embeddings.embed(tenantId, query);
        if (qEmb.isEmpty()) return out;

        Embedding target = qEmb.get();
        int effectiveLimit = Math.max(1, limit);

        if (vectorSupport.isAvailable()) {
            String vecLiteral = vectorLiteral(target.vector());
            jdbc.sql("""
                            select sv.skill_id,
                                   max(1 - (se.embedding <=> cast(? as vector))) as sim
                            from skill_embedding se
                            join skill_version sv on sv.id = se.version_id and sv.state = 'PUBLISHED'
                            where se.model_key = ?
                              and se.dimensions = ?
                              and se.embedding is not null
                              and (1 - (se.embedding <=> cast(? as vector))) >= 0.15
                            group by sv.skill_id
                            order by sim desc
                            limit ?""")
                    .params(vecLiteral, target.modelKey(), target.vector().length, vecLiteral, effectiveLimit)
                    .query(rs -> {
                        out.put(rs.getObject(1, UUID.class), rs.getDouble(2));
                    });
            if (!out.isEmpty()) {
                return out;
            }
        }

        List<Map<String, Object>> rows = jdbc.sql("""
                        select sv.skill_id, se.embedding_json
                        from skill_embedding se
                        join skill_version sv on sv.id = se.version_id and sv.state = 'PUBLISHED'
                        where se.model_key = ? and se.dimensions = ? and se.embedding_json is not null""")
                .params(target.modelKey(), target.vector().length)
                .query((rs, i) -> Map.<String, Object>of(
                        "skillId", rs.getObject(1, UUID.class),
                        "json", rs.getString(2)))
                .list();

        List<Map.Entry<UUID, Double>> scored = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            try {
                float[] vec = objectMapper.readValue((String) row.get("json"), float[].class);
                double sim = cosineSimilarity(target.vector(), vec);
                if (sim >= 0.15) {
                    scored.add(Map.entry((UUID) row.get("skillId"), sim));
                }
            } catch (Exception ex) {
                log.warn("Stored embedding of skill {} is unreadable and was skipped: {}", row.get("skillId"), ex.getMessage());
            }
        }
        scored.sort(Map.Entry.<UUID, Double>comparingByValue().reversed());
        for (Map.Entry<UUID, Double> entry : scored) {
            out.putIfAbsent(entry.getKey(), entry.getValue());
            if (out.size() >= effectiveLimit) break;
        }
        return out;
    }

    private static double cosineSimilarity(float[] a, float[] b) {
        if (a.length != b.length || a.length == 0) return 0;
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        double denom = Math.sqrt(na) * Math.sqrt(nb);
        return denom == 0 ? 0 : dot / denom;
    }

    private static String vectorLiteral(float[] v) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < v.length; i++) {
            if (i > 0) b.append(',');
            b.append(v[i]);
        }
        return b.append(']').toString();
    }
}
