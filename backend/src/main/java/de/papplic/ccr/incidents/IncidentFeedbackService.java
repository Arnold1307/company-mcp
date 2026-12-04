package de.papplic.ccr.incidents;

import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.evidence.IncidentClosedStoredEvent;
import de.papplic.ccr.ruleproposal.RuleProposalInboxService;
import de.papplic.ccr.ruleproposal.RuleProposalModels.RuleProposalDto;
import de.papplic.ccr.ruleproposal.RuleProposalModels.RuleProposalExampleDto;
import de.papplic.ccr.ruleproposal.RuleProposalModels.RuleProposalResponse;
import de.papplic.ccr.ruleproposal.RuleProposalModels.RuleProposalsPayload;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Verarbeitet abgeschlossene Produktions-Incidents ({@code incident.closed}, WS-10 A-3 bis A-6).
 *
 * <ul>
 *   <li>Idempotent je {@code (tenant_id, event_id)} und {@code (tenant_id, incident_id)} (AK-3).</li>
 *   <li>Ermittelt plausible Spec-Kandidaten aus dem Release-Nachweis ohne Auto-Zuordnung (AK-2).</li>
 *   <li>Erzeugt genau einen Regelvorschlag im Status {@code OPEN} über {@link RuleProposalInboxService} (AK-1).</li>
 *   <li>Leitet optional fehlertolerant an {@code ai-learning} und (bei expliziter/bestätigter Spec)
 *       an {@code SpecLab} weiter.</li>
 * </ul>
 */
@Slf4j
@Service
public class IncidentFeedbackService {

    public record SpecCandidateDto(String specRef, Integer specVersion, String sourceReleaseId, String confidence) {}

    public record IncidentRecordDto(
            UUID id,
            UUID eventId,
            String incidentId,
            String severity,
            String serviceName,
            String releaseId,
            String summary,
            String ursache,
            List<String> lehren,
            String confirmedSpecRef,
            String confirmedBy,
            Instant confirmedAt,
            UUID ruleProposalId,
            String aiLearningStatus,
            String speclabStatus,
            List<SpecCandidateDto> specCandidates,
            Instant createdAt) {}

    public record ConfirmSpecRequest(String specRef) {}

    private record PersistedIncident(
            UUID recordId,
            String incidentId,
            String severity,
            String serviceName,
            String releaseId,
            String summary,
            String ursache,
            List<String> lehren,
            String explicitSpecRef) {}

    private record SpecCandidate(String specRef, Integer specVersion, String sourceReleaseId, String confidence) {}

    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final RuleProposalInboxService ruleProposals;
    private final ObjectMapper objectMapper;
    private final HttpClient http;
    private final Clock clock;
    private final String aiLearningUrl;
    private final String aiLearningToken;
    private final String speclabUrl;
    private final String speclabToken;

    @Autowired
    public IncidentFeedbackService(
            JdbcClient jdbc,
            TenantTx tenantTx,
            RuleProposalInboxService ruleProposals,
            ObjectMapper objectMapper,
            @Value("${company-mcp.incidents.ai-learning-url:}") String aiLearningUrl,
            @Value("${company-mcp.incidents.ai-learning-token:}") String aiLearningToken,
            @Value("${company-mcp.incidents.speclab-url:}") String speclabUrl,
            @Value("${company-mcp.incidents.speclab-token:}") String speclabToken) {
        this(
                jdbc,
                tenantTx,
                ruleProposals,
                objectMapper,
                HttpClient.newBuilder().connectTimeout(TIMEOUT).build(),
                Clock.systemUTC(),
                aiLearningUrl,
                aiLearningToken,
                speclabUrl,
                speclabToken);
    }

    IncidentFeedbackService(
            JdbcClient jdbc,
            TenantTx tenantTx,
            RuleProposalInboxService ruleProposals,
            ObjectMapper objectMapper,
            HttpClient http,
            Clock clock,
            String aiLearningUrl,
            String aiLearningToken,
            String speclabUrl,
            String speclabToken) {
        this.jdbc = jdbc;
        this.tenantTx = tenantTx;
        this.ruleProposals = ruleProposals;
        this.objectMapper = objectMapper;
        this.http = http;
        this.clock = clock;
        this.aiLearningUrl = aiLearningUrl == null ? "" : aiLearningUrl.strip();
        this.aiLearningToken = aiLearningToken == null ? "" : aiLearningToken.strip();
        this.speclabUrl = speclabUrl == null ? "" : speclabUrl.strip();
        this.speclabToken = speclabToken == null ? "" : speclabToken.strip();
    }

    public void processClosedIncident(IncidentClosedStoredEvent event) {
        if (event == null || event.tenantId() == null || event.eventId() == null) {
            return;
        }
        Map<String, Object> payload = event.payload() == null ? Map.of() : event.payload();
        String incidentId = textOrFallback(payload, "incident_id", event.eventId().toString());
        String severity = textOrFallback(payload, "severity", "medium");
        String serviceName = textOrFallback(payload, "betroffener_dienst", "unknown");
        String releaseId = optionalText(payload, "release_id");
        String summary = textOrFallback(payload, "summary", incidentId);
        String ursache = textOrFallback(payload, "ursache", summary);
        List<String> lehren = stringList(payload.get("lehren"), ursache);
        String explicitSpecRef = event.explicitSpecRef() != null && !event.explicitSpecRef().isBlank()
                ? event.explicitSpecRef().trim()
                : optionalText(payload, "spec_ref");

        PersistedIncident created = tenantTx.run(event.tenantId(), () -> {
            Optional<UUID> existing = jdbc.sql("""
                            SELECT id FROM tpr_incident_record
                            WHERE event_id = ? OR incident_id = ?
                            LIMIT 1
                            """)
                    .params(event.eventId(), incidentId)
                    .query(UUID.class)
                    .optional();
            if (existing.isPresent()) {
                return null;
            }

            UUID recordId = UUID.randomUUID();
            Timestamp now = Timestamp.from(Instant.now(clock));
            String lehrenJson = objectMapper.writeValueAsString(lehren);

            jdbc.sql("""
                            INSERT INTO tpr_incident_record (
                                id, tenant_id, event_id, incident_id, severity, service_name,
                                release_id, summary, ursache, lehren_json, created_at
                            )
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?)
                            """)
                    .params(recordId, event.tenantId(), event.eventId(), incidentId, severity,
                            serviceName, releaseId, summary, ursache, lehrenJson, now)
                    .update();

            List<SpecCandidate> candidates = resolveSpecCandidates(explicitSpecRef, releaseId);
            for (SpecCandidate candidate : candidates) {
                jdbc.sql("""
                                INSERT INTO tpr_incident_spec_candidate (
                                    id, tenant_id, incident_record_id, spec_ref, spec_version,
                                    source_release_id, confidence, created_at
                                )
                                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                                ON CONFLICT (incident_record_id, spec_ref) DO NOTHING
                                """)
                        .params(UUID.randomUUID(), event.tenantId(), recordId, candidate.specRef(),
                                candidate.specVersion(), candidate.sourceReleaseId(), candidate.confidence(), now)
                        .update();
            }

            UUID proposalId = createRuleProposal(
                    event.tenantId(), incidentId, severity, serviceName, summary, ursache, lehren);
            if (proposalId != null) {
                jdbc.sql("UPDATE tpr_incident_record SET rule_proposal_id = ? WHERE id = ?")
                        .params(proposalId, recordId)
                        .update();
            }

            return new PersistedIncident(
                    recordId, incidentId, severity, serviceName, releaseId,
                    summary, ursache, lehren, explicitSpecRef);
        });

        if (created == null) {
            return; // Duplikat (AK-3): keine zweite Verarbeitung und kein erneuter Vorschlag.
        }

        String aiStatus = forwardToAiLearning(event.tenantId(), created, event.traceId());
        String speclabStatus = created.explicitSpecRef() != null
                ? forwardHintToSpecLab(created.explicitSpecRef(), created, event.traceId())
                : "SKIPPED";

        tenantTx.runVoid(event.tenantId(), () -> jdbc.sql("""
                        UPDATE tpr_incident_record
                        SET ai_learning_status = ?, speclab_status = ?
                        WHERE id = ?
                        """)
                .params(aiStatus, speclabStatus, created.recordId())
                .update());
    }

    public List<IncidentRecordDto> listIncidents(UUID tenantId) {
        return tenantTx.run(tenantId, () -> {
            List<IncidentRecordDto> records = jdbc.sql("""
                            SELECT id, event_id, incident_id, severity, service_name, release_id,
                                   summary, ursache, CAST(lehren_json AS text), confirmed_spec_ref,
                                   confirmed_by, confirmed_at, rule_proposal_id, ai_learning_status,
                                   speclab_status, created_at
                            FROM tpr_incident_record
                            ORDER BY created_at DESC
                            """)
                    .query(this::mapRecordRow)
                    .list();
            List<IncidentRecordDto> enriched = new ArrayList<>(records.size());
            for (IncidentRecordDto row : records) {
                enriched.add(withCandidates(row, loadCandidates(row.id())));
            }
            return enriched;
        });
    }

    public IncidentRecordDto confirmSpec(UUID tenantId, String incidentId, String specRef, String username) {
        if (specRef == null || specRef.isBlank()) {
            throw new BadInputException("specRef darf nicht leer sein.");
        }
        String normalizedSpecRef = specRef.trim();
        Timestamp now = Timestamp.from(Instant.now(clock));

        IncidentRecordDto updated = tenantTx.run(tenantId, () -> {
            IncidentRecordDto existing = jdbc.sql("""
                            SELECT id, event_id, incident_id, severity, service_name, release_id,
                                   summary, ursache, CAST(lehren_json AS text), confirmed_spec_ref,
                                   confirmed_by, confirmed_at, rule_proposal_id, ai_learning_status,
                                   speclab_status, created_at
                            FROM tpr_incident_record
                            WHERE incident_id = ?
                            """)
                    .param(incidentId)
                    .query(this::mapRecordRow)
                    .optional()
                    .orElseThrow(() -> new NotFoundException("Incident nicht gefunden: " + incidentId));

            jdbc.sql("""
                            UPDATE tpr_incident_record
                            SET confirmed_spec_ref = ?, confirmed_by = ?, confirmed_at = ?
                            WHERE id = ?
                            """)
                    .params(normalizedSpecRef, username == null ? "reviewer" : username, now, existing.id())
                    .update();

            jdbc.sql("""
                            INSERT INTO tpr_incident_spec_candidate (
                                id, tenant_id, incident_record_id, spec_ref, confidence, created_at
                            )
                            VALUES (?, ?, ?, ?, 'CONFIRMED', ?)
                            ON CONFLICT (incident_record_id, spec_ref)
                            DO UPDATE SET confidence = 'CONFIRMED'
                            """)
                    .params(UUID.randomUUID(), tenantId, existing.id(), normalizedSpecRef, now)
                    .update();

            IncidentRecordDto row = jdbc.sql("""
                            SELECT id, event_id, incident_id, severity, service_name, release_id,
                                   summary, ursache, CAST(lehren_json AS text), confirmed_spec_ref,
                                   confirmed_by, confirmed_at, rule_proposal_id, ai_learning_status,
                                   speclab_status, created_at
                            FROM tpr_incident_record
                            WHERE id = ?
                            """)
                    .param(existing.id())
                    .query(this::mapRecordRow)
                    .single();
            return withCandidates(row, loadCandidates(row.id()));
        });

        String speclabStatus = forwardHintToSpecLab(
                normalizedSpecRef,
                new PersistedIncident(updated.id(), updated.incidentId(), updated.severity(),
                        updated.serviceName(), updated.releaseId(), updated.summary(),
                        updated.ursache(), updated.lehren(), normalizedSpecRef),
                null);
        if (!"SKIPPED".equals(speclabStatus)) {
            tenantTx.runVoid(tenantId, () -> jdbc.sql("UPDATE tpr_incident_record SET speclab_status = ? WHERE id = ?")
                    .params(speclabStatus, updated.id())
                    .update());
            return new IncidentRecordDto(
                    updated.id(), updated.eventId(), updated.incidentId(), updated.severity(),
                    updated.serviceName(), updated.releaseId(), updated.summary(), updated.ursache(),
                    updated.lehren(), updated.confirmedSpecRef(), updated.confirmedBy(), updated.confirmedAt(),
                    updated.ruleProposalId(), updated.aiLearningStatus(), speclabStatus,
                    updated.specCandidates(), updated.createdAt());
        }
        return updated;
    }

    private List<SpecCandidate> resolveSpecCandidates(String explicitSpecRef, String releaseId) {
        if (explicitSpecRef != null && !explicitSpecRef.isBlank()) {
            return List.of(new SpecCandidate(explicitSpecRef.trim(), null, releaseId, "EXPLICIT"));
        }

        List<SpecCandidate> candidates = new ArrayList<>();
        Map<String, SpecCandidate> unique = new LinkedHashMap<>();

        List<Map<String, Object>> evidenceRows;
        if (releaseId != null && !releaseId.isBlank()) {
            evidenceRows = jdbc.sql("""
                            SELECT release_id, CAST(document AS text) AS doc
                            FROM evidence_revision
                            WHERE release_id = ?
                            ORDER BY revision DESC
                            LIMIT 1
                            """)
                    .param(releaseId)
                    .query((rs, n) -> Map.<String, Object>of(
                            "release_id", rs.getString("release_id"),
                            "doc", rs.getString("doc")))
                    .list();
        } else {
            evidenceRows = jdbc.sql("""
                            SELECT release_id, CAST(document AS text) AS doc
                            FROM evidence_revision
                            ORDER BY built_at DESC, revision DESC
                            LIMIT 3
                            """)
                    .query((rs, n) -> Map.<String, Object>of(
                            "release_id", rs.getString("release_id"),
                            "doc", rs.getString("doc")))
                    .list();
        }

        for (Map<String, Object> row : evidenceRows) {
            String srcRelease = (String) row.get("release_id");
            String docText = (String) row.get("doc");
            try {
                JsonNode doc = objectMapper.readTree(docText);
                JsonNode specs = doc.get("specs");
                if (specs != null && specs.isArray()) {
                    for (JsonNode s : specs) {
                        String ref = s.path("ref").stringValue("");
                        if (!ref.isBlank() && unique.size() < 10) {
                            Integer ver = s.hasNonNull("version") ? s.path("version").intValue() : null;
                            unique.putIfAbsent(ref, new SpecCandidate(ref, ver, srcRelease, "CANDIDATE"));
                        }
                    }
                }
            } catch (Exception e) {
                log.debug("Konnte evidence_revision nicht parsen: {}", e.getMessage());
            }
        }

        if (unique.isEmpty()) {
            List<SpecCandidate> fallback = jdbc.sql("""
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
            for (SpecCandidate cand : fallback) {
                unique.putIfAbsent(cand.specRef(), cand);
            }
        }

        candidates.addAll(unique.values());
        return candidates;
    }

    private UUID createRuleProposal(
            UUID tenantId,
            String incidentId,
            String severity,
            String serviceName,
            String summary,
            String ursache,
            List<String> lehren) {
        String ruleId = "incident-" + sanitizeRuleKey(incidentId);
        String title = truncate("Regel aus Incident " + incidentId + ": " + summary, 200);
        String proposalSummary = truncate(
                ursache + " — Lehren: " + String.join("; ", lehren), 1000);
        List<RuleProposalExampleDto> examples = List.of(new RuleProposalExampleDto(
                serviceName, null, incidentId, summary, "incident", severity));

        RuleProposalDto item = new RuleProposalDto(
                1, "draft", Boolean.TRUE, "company-mcp", ruleId, title, proposalSummary, 1, 1, examples);
        RuleProposalsPayload payload = new RuleProposalsPayload(
                1, List.of(item), null, null, null, null, null, null, null, null, null, null,
                "incident.closed", ruleId, null, null, null, null);
        List<RuleProposalResponse> created = ruleProposals.ingest(tenantId, payload);
        return created.isEmpty() ? null : created.getFirst().id();
    }

    private String forwardToAiLearning(UUID tenantId, PersistedIncident incident, String traceId) {
        if (aiLearningUrl.isBlank()) {
            return "SKIPPED";
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("incidentId", incident.incidentId());
        body.put("severity", incident.severity());
        body.put("summary", incident.summary());
        body.put("ursache", incident.ursache());
        body.put("lehren", incident.lehren());
        body.put("betroffenerDienst", incident.serviceName());
        if (incident.releaseId() != null) {
            body.put("releaseId", incident.releaseId());
        }
        if (incident.explicitSpecRef() != null) {
            body.put("specRef", incident.explicitSpecRef());
        }
        return postJson(aiLearningUrl, body, "X-Incident-Token", aiLearningToken, tenantId.toString(), traceId);
    }

    private String forwardHintToSpecLab(String specRef, PersistedIncident incident, String traceId) {
        if (speclabUrl.isBlank() || specRef == null || specRef.isBlank()) {
            return "SKIPPED";
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("specRef", specRef);
        body.put("incidentId", incident.incidentId());
        body.put("severity", incident.severity());
        body.put("summary", incident.summary());
        body.put("ursache", incident.ursache());
        body.put("lehren", incident.lehren());
        body.put("betroffenerDienst", incident.serviceName());
        if (incident.releaseId() != null) {
            body.put("releaseId", incident.releaseId());
        }
        return postJson(speclabUrl, body, "X-SpecLab-Incident-Token", speclabToken, null, traceId);
    }

    private String postJson(
            String url,
            Map<String, Object> body,
            String tokenHeader,
            String tokenValue,
            String tenantId,
            String traceId) {
        try {
            byte[] json = objectMapper.writeValueAsBytes(body);
            HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(TIMEOUT)
                    .header("Content-Type", "application/json");
            if (tokenValue != null && !tokenValue.isBlank()) {
                req.header(tokenHeader, tokenValue);
            }
            if (tenantId != null && !tenantId.isBlank()) {
                req.header("X-SDLC-Tenant-Id", tenantId);
            }
            if (traceId != null && traceId.matches("^[0-9a-f]{32}$")) {
                String spanId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
                req.header("traceparent", "00-" + traceId + "-" + spanId + "-01");
            }
            HttpResponse<Void> resp = http.send(
                    req.POST(HttpRequest.BodyPublishers.ofByteArray(json)).build(),
                    HttpResponse.BodyHandlers.discarding());
            return resp.statusCode() >= 200 && resp.statusCode() < 300 ? "SENT" : "FAILED";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Incident-Weiterleitung an {} unterbrochen", url);
            return "FAILED";
        } catch (Exception e) {
            log.warn("Incident-Weiterleitung an {} fehlgeschlagen ({})", url, e.getClass().getSimpleName());
            return "FAILED";
        }
    }

    private List<SpecCandidateDto> loadCandidates(UUID recordId) {
        return jdbc.sql("""
                        SELECT spec_ref, spec_version, source_release_id, confidence
                        FROM tpr_incident_spec_candidate
                        WHERE incident_record_id = ?
                        ORDER BY created_at ASC, spec_ref ASC
                        """)
                .param(recordId)
                .query((rs, n) -> new SpecCandidateDto(
                        rs.getString("spec_ref"),
                        (Integer) rs.getObject("spec_version"),
                        rs.getString("source_release_id"),
                        rs.getString("confidence")))
                .list();
    }

    private IncidentRecordDto mapRecordRow(ResultSet rs, int rowNum) throws SQLException {
        String lehrenText = rs.getString(9);
        List<String> lehren = List.of();
        if (lehrenText != null && !lehrenText.isBlank()) {
            try {
                lehren = objectMapper.readValue(lehrenText, new TypeReference<>() {});
            } catch (Exception ignored) {
                lehren = List.of();
            }
        }
        Timestamp confirmedAt = rs.getTimestamp(12);
        return new IncidentRecordDto(
                rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class),
                rs.getString(3),
                rs.getString(4),
                rs.getString(5),
                rs.getString(6),
                rs.getString(7),
                rs.getString(8),
                lehren,
                rs.getString(10),
                rs.getString(11),
                confirmedAt == null ? null : confirmedAt.toInstant(),
                rs.getObject(13, UUID.class),
                rs.getString(14),
                rs.getString(15),
                List.of(),
                rs.getTimestamp(16).toInstant());
    }

    private static IncidentRecordDto withCandidates(IncidentRecordDto row, List<SpecCandidateDto> candidates) {
        return new IncidentRecordDto(
                row.id(), row.eventId(), row.incidentId(), row.severity(), row.serviceName(),
                row.releaseId(), row.summary(), row.ursache(), row.lehren(),
                row.confirmedSpecRef(), row.confirmedBy(), row.confirmedAt(),
                row.ruleProposalId(), row.aiLearningStatus(), row.speclabStatus(),
                candidates, row.createdAt());
    }

    private static String optionalText(Map<String, Object> payload, String key) {
        Object v = payload.get(key);
        return v instanceof String s && !s.isBlank() ? s.trim() : null;
    }

    private static String textOrFallback(Map<String, Object> payload, String key, String fallback) {
        String val = optionalText(payload, key);
        return val != null ? val : fallback;
    }

    private static List<String> stringList(Object raw, String fallback) {
        List<String> out = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof String s && !s.isBlank()) {
                    out.add(s.trim());
                }
            }
        }
        return out.isEmpty() ? List.of(fallback) : List.copyOf(out);
    }

    private static String sanitizeRuleKey(String raw) {
        String s = raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]+", "-").replaceAll("^-+|-+$", "");
        return s.isEmpty() ? "unknown" : s;
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
