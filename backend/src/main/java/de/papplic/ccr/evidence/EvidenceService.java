package de.papplic.ccr.evidence;

import de.papplic.ccr.evidence.EvidenceDocument.Integrity;
import de.papplic.ccr.evidence.EvidenceDocument.Release;
import de.papplic.ccr.iam.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Baut Nachweise aus dem Ereignisspeicher und speichert sie als Revisionen (WS-06 T7, Spec A-3 bis A-5).
 *
 * <p><b>Zuordnung Release zu Ereignissen</b> (sdlc-event/v1 hat kein release_id-Feld):
 * <ol>
 *   <li>Das Ereignis {@code release.deployed} mit {@code payload.release_id} liefert Umgebung
 *       ({@code environment}), Commit-Bereich ({@code commit_from}, {@code commit_to}) und die enthaltenen
 *       Aufgaben ({@code tasks}, Liste von task_ref). Gibt es mehrere, zählt das neueste.</li>
 *   <li>Aufgaben-Ereignisse: alle Ereignisse mit {@code task_ref} aus {@code tasks}.</li>
 *   <li>Spec-Ereignisse: {@code spec.approved} und {@code llm.run} mit derselben spec_ref-Version
 *       (ref, version, checksum) wie die Aufgaben-Ereignisse.</li>
 *   <li>Wiki: {@code wiki.updated} mit trace_id eines der obigen Ereignisse.</li>
 * </ol>
 * Die Auswahl übergibt der Service an {@link EvidenceBuilder}, der doppelte event_id ausfiltert.
 *
 * <p>Revisionen: Jeder Bau ist eine neue Zeile. Die vorige Revision desselben Release wird als
 * {@code previous} übergeben, damit {@code previous_hash} gesetzt wird. Gleichzeitige Bauten
 * desselben Release scheitern an der Eindeutigkeit und werden als Konflikt gemeldet.
 */
@Service
@RequiredArgsConstructor
public class EvidenceService {

    private static final String SQLSTATE_UNIQUE_VIOLATION = "23505";

    private static final String SQL_RELEASE_DEPLOYED = """
            SELECT CAST(envelope AS text) FROM sdlc_event
            WHERE event_type = 'release.deployed' AND envelope -> 'payload' ->> 'release_id' = :releaseId
            ORDER BY occurred_at DESC LIMIT 1
            """;
    private static final String SQL_BY_TASK = "SELECT CAST(envelope AS text) FROM sdlc_event WHERE task_ref IN (:values)";
    private static final String SQL_BY_SPEC = """
            SELECT CAST(envelope AS text) FROM sdlc_event
            WHERE spec_ref IN (:values) AND event_type IN ('spec.approved', 'llm.run')
            """;
    private static final String SQL_WIKI_BY_TRACE = """
            SELECT CAST(envelope AS text) FROM sdlc_event
            WHERE trace_id IN (:values) AND event_type = 'wiki.updated'
            """;
    private static final String SQL_SPEC_BY_TRACE = """
            SELECT CAST(envelope AS text) FROM sdlc_event
            WHERE trace_id IN (:values) AND event_type IN ('spec.approved', 'llm.run')
            """;
    private static final String SQL_TESTS_BY_COMMIT = """
            SELECT CAST(envelope AS text) FROM sdlc_event
            WHERE event_type = 'test.completed' AND envelope -> 'payload' ->> 'commit' IN (:values)
            """;
    private static final String SQL_TESTS_BY_TRACE = """
            SELECT CAST(envelope AS text) FROM sdlc_event
            WHERE trace_id IN (:values) AND event_type = 'test.completed'
            """;
    private static final String SQL_LATEST_RELEASES = """
            SELECT r.release_id, CAST(r.document AS text), r.built_at,
                   (SELECT e.envelope -> 'payload' ->> 'project_slug'
                    FROM sdlc_event e
                    WHERE e.event_type = 'release.deployed'
                      AND e.envelope -> 'payload' ->> 'release_id' = r.release_id
                    ORDER BY e.occurred_at DESC
                    LIMIT 1) AS project_slug
            FROM evidence_revision r
            WHERE r.tenant_id = :tenantId
              AND r.revision = (
                  SELECT MAX(latest.revision)
                  FROM evidence_revision latest
                  WHERE latest.tenant_id = r.tenant_id AND latest.release_id = r.release_id
              )
            ORDER BY r.built_at DESC, r.release_id
            """;

    /** Eine gespeicherte Revision. {@code document} ist das JSON wie gespeichert (inkl. integrity.hash). */
    public record StoredRevision(int revision, String hash, String document) {}

    /** Neueste Nachweisrevision je Release für die Übersichtsseite. */
    public record ReleaseSummary(String releaseId, String projectSlug, String status, Instant builtAt) {}

    /** Kein Release mit diesem Bezeichner, oder noch keine Revision gebaut. */
    public static class NotFoundException extends RuntimeException {
        public NotFoundException(String message) {
            super(message);
        }
    }

    /** Ein paralleler Bau hat dieselbe Revision schon angelegt. */
    public static class ConflictException extends RuntimeException {
        public ConflictException(String message) {
            super(message);
        }
    }

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;

    /** Neueste gespeicherte Revision, sofern vorhanden. Lesen schreibt nichts. */
    public Optional<StoredRevision> latest(UUID tenantId, String releaseId) {
        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            return latestRevision(releaseId);
        });
    }

    /** Neueste gespeicherte Nachweisrevision je Release, ohne Schreibzugriff. */
    public List<ReleaseSummary> releases(UUID tenantId) {
        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            List<?> rows = entityManager.createNativeQuery(SQL_LATEST_RELEASES)
                    .setParameter("tenantId", tenantId)
                    .getResultList();
            List<ReleaseSummary> releases = new ArrayList<>();
            for (Object value : rows) {
                Object[] row = (Object[]) value;
                JsonNode document = objectMapper.readTree((String) row[1]);
                String projectSlug = row[3] == null ? null : (String) row[3];
                releases.add(new ReleaseSummary(
                        (String) row[0],
                        projectSlug,
                        text(document, "status"),
                        (Instant) row[2]));
            }
            return releases;
        });
    }

    /**
     * Baut eine neue Revision aus den gespeicherten Ereignissen und speichert sie.
     *
     * @throws NotFoundException    wenn kein release.deployed für {@code releaseId} existiert
     * @throws IllegalArgumentException wenn Ereignisse oder Release-Angaben die Bauregeln verletzen
     * @throws ConflictException    wenn ein paralleler Bau dieselbe Revision angelegt hat
     */
    public StoredRevision build(UUID tenantId, String releaseId, String builtBy) {
        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);

            JsonNode deployed = releaseDeployed(releaseId)
                    .orElseThrow(() -> new NotFoundException("Release unbekannt: " + releaseId));
            JsonNode payload = deployed.get("payload");
            JsonNode commitRange = payload == null ? null : payload.get("commit_range");
            String commitFrom = firstNonBlank(text(payload, "commit_from"), text(commitRange, "from"));
            String commitTo = firstNonBlank(text(payload, "commit_to"), text(commitRange, "to"));
            List<String> tasks = strings(payload, "tasks");
            if (tasks.isEmpty()) {
                tasks = strings(payload, "merged_tasks");
            }
            EvidenceBuilder.ReleaseInfo info = new EvidenceBuilder.ReleaseInfo(
                    releaseId,
                    Instant.now(),
                    builtBy,
                    normalizeEnvironment(text(payload, "environment")),
                    commitFrom,
                    commitTo);

            List<EvidenceEvent> events = selectEvents(tasks, commitTo, text(deployed, "trace_id"));
            EvidenceDocument previous = latestRevision(releaseId)
                    .map(stored -> previousPlaceholder(releaseId, stored))
                    .orElse(null);

            EvidenceDocument document = EvidenceBuilder.build(info, events, previous);
            String json = document.canonicalJson();
            insert(tenantId, document, json);
            return new StoredRevision(document.release().revision(), document.integrity().hash(), json);
        });
    }

    // ---- Auswahl der Ereignisse --------------------------------------------

    private List<EvidenceEvent> selectEvents(List<String> tasks, String commitTo, String deployTraceId) {
        Map<UUID, EvidenceEvent> byId = new LinkedHashMap<>();
        if (tasks.isEmpty() && (deployTraceId == null || deployTraceId.isBlank())) {
            return List.of();
        }

        List<EvidenceEvent> taskEvents = tasks.isEmpty() ? List.of() : toEvents(envelopes(SQL_BY_TASK, tasks));
        put(byId, taskEvents);

        Set<String> specKeys = new HashSet<>();
        TreeSet<String> specRefs = new TreeSet<>();
        TreeSet<String> commits = new TreeSet<>();
        if (commitTo != null && !commitTo.isBlank()) {
            commits.add(commitTo);
        }
        for (EvidenceEvent event : taskEvents) {
            if (event.specRef() != null) {
                specKeys.add(specKey(event.specRef()));
                specRefs.add(event.specRef().ref());
            }
            Object mergeCommit = event.payload().get("merge_commit");
            if (mergeCommit instanceof String s && !s.isBlank()) {
                commits.add(s);
            }
            if (event.payload().get("commits") instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof String s && !s.isBlank()) {
                        commits.add(s);
                    }
                }
            }
        }

        List<EvidenceEvent> specEvents = new ArrayList<>();
        if (!specRefs.isEmpty()) {
            for (EvidenceEvent event : toEvents(envelopes(SQL_BY_SPEC, specRefs))) {
                if (event.specRef() != null && specKeys.contains(specKey(event.specRef()))) {
                    specEvents.add(event);
                }
            }
        }
        put(byId, specEvents);

        TreeSet<String> traces = new TreeSet<>();
        taskEvents.forEach(e -> traces.add(e.traceId()));
        specEvents.forEach(e -> traces.add(e.traceId()));
        if (deployTraceId != null && !deployTraceId.isBlank()) {
            traces.add(deployTraceId);
        }
        if (!traces.isEmpty()) {
            put(byId, toEvents(envelopes(SQL_SPEC_BY_TRACE, traces)));
            put(byId, toEvents(envelopes(SQL_WIKI_BY_TRACE, traces)));
            put(byId, toEvents(envelopes(SQL_TESTS_BY_TRACE, traces)));
        }
        if (!commits.isEmpty()) {
            put(byId, toEvents(envelopes(SQL_TESTS_BY_COMMIT, commits)));
        }
        return new ArrayList<>(byId.values());
    }

    private static void put(Map<UUID, EvidenceEvent> byId, List<EvidenceEvent> events) {
        for (EvidenceEvent event : events) {
            byId.putIfAbsent(event.eventId(), event);
        }
    }

    private Optional<JsonNode> releaseDeployed(String releaseId) {
        List<?> rows = entityManager.createNativeQuery(SQL_RELEASE_DEPLOYED)
                .setParameter("releaseId", releaseId)
                .getResultList();
        return rows.isEmpty() ? Optional.empty() : Optional.of(objectMapper.readTree((String) rows.getFirst()));
    }

    private List<JsonNode> envelopes(String sql, Collection<String> values) {
        List<?> rows = entityManager.createNativeQuery(sql)
                .setParameter("values", values)
                .getResultList();
        List<JsonNode> envelopes = new ArrayList<>();
        for (Object row : rows) {
            envelopes.add(objectMapper.readTree((String) row));
        }
        return envelopes;
    }

    private List<EvidenceEvent> toEvents(List<JsonNode> envelopes) {
        List<EvidenceEvent> events = new ArrayList<>();
        for (JsonNode envelope : envelopes) {
            events.add(toEvent(envelope));
        }
        return events;
    }

    @SuppressWarnings("unchecked")
    private EvidenceEvent toEvent(JsonNode envelope) {
        EvidenceEvent.SpecRef specRef = null;
        JsonNode spec = envelope.get("spec_ref");
        if (spec != null && !spec.isNull()) {
            specRef = new EvidenceEvent.SpecRef(text(spec, "ref"), spec.get("version").asInt(), text(spec, "checksum"));
        }
        Map<String, Object> payload = objectMapper.convertValue(envelope.get("payload"), Map.class);
        return new EvidenceEvent(
                UUID.fromString(text(envelope, "event_id")),
                text(envelope, "event_type"),
                OffsetDateTime.parse(text(envelope, "occurred_at")).toInstant(),
                text(envelope, "trace_id"),
                specRef,
                payload);
    }

    private static String specKey(EvidenceEvent.SpecRef specRef) {
        return specRef.ref() + "|" + specRef.version() + "|" + specRef.checksum();
    }

    // ---- Revisionen ---------------------------------------------------------

    private Optional<StoredRevision> latestRevision(String releaseId) {
        List<?> rows = entityManager.createNativeQuery("""
                        SELECT revision, hash, CAST(document AS text) FROM evidence_revision
                        WHERE release_id = :releaseId ORDER BY revision DESC LIMIT 1
                        """)
                .setParameter("releaseId", releaseId)
                .getResultList();
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        Object[] row = (Object[]) rows.getFirst();
        return Optional.of(new StoredRevision(((Number) row[0]).intValue(), (String) row[1], (String) row[2]));
    }

    /**
     * Der Builder liest von der vorigen Revision nur Release-Kennung, Revisionsnummer und Hash.
     * Die übrigen Felder bleiben leer.
     */
    private static EvidenceDocument previousPlaceholder(String releaseId, StoredRevision stored) {
        return new EvidenceDocument(null,
                new Release(releaseId, null, null, null, null, null, stored.revision()),
                List.of(), List.of(), List.of(), List.of(), List.of(),
                new Integrity(EvidenceDocument.HASH_ALGORITHM, stored.hash(), null));
    }

    private void insert(UUID tenantId, EvidenceDocument document, String json) {
        int revision = document.release().revision();
        try {
            entityManager.createNativeQuery("""
                            INSERT INTO evidence_revision
                                (tenant_id, release_id, revision, built_at, document, hash, previous_hash)
                            VALUES
                                (:tenantId, :releaseId, :revision, :builtAt, CAST(:document AS jsonb), :hash, :previousHash)
                            """)
                    .setParameter("tenantId", tenantId)
                    .setParameter("releaseId", document.release().id())
                    .setParameter("revision", revision)
                    .setParameter("builtAt", OffsetDateTime.ofInstant(document.release().builtAt(), ZoneOffset.UTC))
                    .setParameter("document", json)
                    .setParameter("hash", document.integrity().hash())
                    .setParameter("previousHash", document.integrity().previousHash())
                    .executeUpdate();
        } catch (PersistenceException e) {
            if (isUniqueViolation(e)) {
                throw new ConflictException("Revision " + revision + " wurde parallel angelegt; bitte erneut bauen.");
            }
            throw e;
        }
    }

    private static boolean isUniqueViolation(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql && SQLSTATE_UNIQUE_VIOLATION.equals(sql.getSQLState())) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    // ---- JSON-Helfer --------------------------------------------------------

    /** Vereinheitlicht den Umgebungsnamen aus deploy.yml ({@code prod}) auf das Schema-Enum ({@code production}). */
    private static String normalizeEnvironment(String raw) {
        return "prod".equals(raw) ? "production" : raw;
    }

    /** Textwert eines Feldes; leer, wenn das Feld fehlt oder null ist. */
    private static String firstNonBlank(String primary, String fallback) {
        return primary != null && !primary.isBlank() ? primary : (fallback != null ? fallback : "");
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.isNull()) {
            return "";
        }
        return value.isString() ? value.stringValue() : value.toString();
    }

    private static List<String> strings(JsonNode node, String field) {
        JsonNode array = node == null ? null : node.get(field);
        List<String> values = new ArrayList<>();
        if (array != null && array.isArray()) {
            for (int i = 0; i < array.size(); i++) {
                JsonNode item = array.get(i);
                if (item != null && item.isString() && !item.stringValue().isEmpty()) {
                    values.add(item.stringValue());
                }
            }
        }
        return values;
    }
}
