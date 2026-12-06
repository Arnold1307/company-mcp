package de.papplic.ccr.incidents;

import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.evidence.IncidentClosedStoredEvent;
import de.papplic.ccr.incidents.SpecCandidateResolver.SpecCandidate;
import de.papplic.ccr.ruleproposal.RuleProposalInboxService;
import de.papplic.ccr.ruleproposal.RuleProposalModels.RuleProposalDto;
import de.papplic.ccr.ruleproposal.RuleProposalModels.RuleProposalExampleDto;
import de.papplic.ccr.ruleproposal.RuleProposalModels.RuleProposalResponse;
import de.papplic.ccr.ruleproposal.RuleProposalModels.RuleProposalsPayload;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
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

    /** Column list shared by every read of {@code tpr_incident_record}; see {@link #mapRecordRow}. */
    private static final String SELECT_RECORD = """
            SELECT id, event_id, incident_id, severity, service_name, release_id,
                   summary, ursache, CAST(lehren_json AS text), confirmed_spec_ref,
                   confirmed_by, confirmed_at, rule_proposal_id, ai_learning_status,
                   speclab_status, created_at
            FROM tpr_incident_record
            """;

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final RuleProposalInboxService ruleProposals;
    private final ObjectMapper objectMapper;
    private final SpecCandidateResolver specCandidates;
    private final IncidentForwarder forwarder;
    private final Clock clock;

    @Autowired
    public IncidentFeedbackService(
            JdbcClient jdbc,
            TenantTx tenantTx,
            RuleProposalInboxService ruleProposals,
            ObjectMapper objectMapper,
            SpecCandidateResolver specCandidates,
            IncidentForwarder forwarder) {
        this(jdbc, tenantTx, ruleProposals, objectMapper, specCandidates, forwarder, Clock.systemUTC());
    }

    IncidentFeedbackService(
            JdbcClient jdbc,
            TenantTx tenantTx,
            RuleProposalInboxService ruleProposals,
            ObjectMapper objectMapper,
            SpecCandidateResolver specCandidates,
            IncidentForwarder forwarder,
            Clock clock) {
        this.jdbc = jdbc;
        this.tenantTx = tenantTx;
        this.ruleProposals = ruleProposals;
        this.objectMapper = objectMapper;
        this.specCandidates = specCandidates;
        this.forwarder = forwarder;
        this.clock = clock;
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

            List<SpecCandidate> candidates = specCandidates.resolve(explicitSpecRef, releaseId);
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

        String aiStatus = forwarder.forwardToAiLearning(event.tenantId(), created, event.traceId());
        String speclabStatus = created.explicitSpecRef() != null
                ? forwarder.forwardHintToSpecLab(created.explicitSpecRef(), created, event.traceId())
                : IncidentForwarder.SKIPPED;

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
            List<IncidentRecordDto> records = jdbc.sql(SELECT_RECORD + "ORDER BY created_at DESC")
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
            IncidentRecordDto existing = jdbc.sql(SELECT_RECORD + "WHERE incident_id = ?")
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

            IncidentRecordDto row = jdbc.sql(SELECT_RECORD + "WHERE id = ?")
                    .param(existing.id())
                    .query(this::mapRecordRow)
                    .single();
            return withCandidates(row, loadCandidates(row.id()));
        });

        String speclabStatus = forwarder.forwardHintToSpecLab(
                normalizedSpecRef,
                new PersistedIncident(updated.id(), updated.incidentId(), updated.severity(),
                        updated.serviceName(), updated.releaseId(), updated.summary(),
                        updated.ursache(), updated.lehren(), normalizedSpecRef),
                null);
        if (!IncidentForwarder.SKIPPED.equals(speclabStatus)) {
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
