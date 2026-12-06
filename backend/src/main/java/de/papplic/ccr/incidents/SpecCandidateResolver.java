package de.papplic.ccr.incidents;

import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds plausible spec candidates for a closed incident (WS-10 AK-2), without assigning one
 * automatically. Order of sources: explicit {@code spec_ref}, then the specs in the newest
 * release evidence (for the given release, or the three newest releases), then approved specs
 * from the event store. Must run inside an active tenant context.
 */
@Slf4j
@Component
class SpecCandidateResolver {

    record SpecCandidate(String specRef, Integer specVersion, String sourceReleaseId, String confidence) {}

    private static final int MAX_EVIDENCE_CANDIDATES = 10;

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;

    SpecCandidateResolver(JdbcClient jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    List<SpecCandidate> resolve(String explicitSpecRef, String releaseId) {
        if (explicitSpecRef != null && !explicitSpecRef.isBlank()) {
            return List.of(new SpecCandidate(explicitSpecRef.trim(), null, releaseId, "EXPLICIT"));
        }

        Map<String, SpecCandidate> unique = new LinkedHashMap<>();
        for (EvidenceRow row : evidenceRows(releaseId)) {
            collectSpecs(row, unique);
        }
        if (unique.isEmpty()) {
            for (SpecCandidate cand : approvedSpecs(releaseId)) {
                unique.putIfAbsent(cand.specRef(), cand);
            }
        }
        return List.copyOf(unique.values());
    }

    private record EvidenceRow(String releaseId, String document) {}

    private List<EvidenceRow> evidenceRows(String releaseId) {
        if (releaseId != null && !releaseId.isBlank()) {
            return jdbc.sql("""
                            SELECT release_id, CAST(document AS text) AS doc
                            FROM evidence_revision
                            WHERE release_id = ?
                            ORDER BY revision DESC
                            LIMIT 1
                            """)
                    .param(releaseId)
                    .query((rs, n) -> new EvidenceRow(rs.getString("release_id"), rs.getString("doc")))
                    .list();
        }
        return jdbc.sql("""
                        SELECT release_id, CAST(document AS text) AS doc
                        FROM evidence_revision
                        ORDER BY built_at DESC, revision DESC
                        LIMIT 3
                        """)
                .query((rs, n) -> new EvidenceRow(rs.getString("release_id"), rs.getString("doc")))
                .list();
    }

    private void collectSpecs(EvidenceRow row, Map<String, SpecCandidate> unique) {
        try {
            JsonNode specs = objectMapper.readTree(row.document()).get("specs");
            if (specs == null || !specs.isArray()) {
                return;
            }
            for (JsonNode s : specs) {
                String ref = s.path("ref").stringValue("");
                if (!ref.isBlank() && unique.size() < MAX_EVIDENCE_CANDIDATES) {
                    Integer ver = s.hasNonNull("version") ? s.path("version").intValue() : null;
                    unique.putIfAbsent(ref, new SpecCandidate(ref, ver, row.releaseId(), "CANDIDATE"));
                }
            }
        } catch (Exception e) {
            log.debug("Konnte evidence_revision nicht parsen: {}", e.getMessage());
        }
    }

    private List<SpecCandidate> approvedSpecs(String releaseId) {
        return jdbc.sql("""
                        SELECT DISTINCT spec_ref, spec_version
                        FROM sdlc_event
                        WHERE event_type = 'spec.approved' AND spec_ref IS NOT NULL
                        ORDER BY spec_ref
                        LIMIT 5
                        """)
                .query((rs, n) -> new SpecCandidate(
                        rs.getString("spec_ref"),
                        (Integer) rs.getObject("spec_version"),
                        releaseId,
                        "CANDIDATE"))
                .list();
    }
}
