package de.papplic.ccr.evidence;

import de.papplic.ccr.iam.TenantContext;
import de.sdlc.contracts.events.Receipt;
import de.sdlc.contracts.events.ReceiptStatus;
import de.sdlc.contracts.events.SdlcEvent;
import jakarta.persistence.EntityManager;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.persistence.PersistenceException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Unveränderlicher, idempotenter Ereignisspeicher für sdlc-event/v1 (WS-06 T2, Spec A-1).
 *
 * <p>Jede Einreichung ergibt eine sdlc-receipt/v1-Bestätigung:
 * <ul>
 *   <li>{@code accepted}: neues Ereignis gespeichert.</li>
 *   <li>{@code duplicate}: dieselbe event_id mit identischem Inhalt ist bereits vorhanden; keine Nebenwirkung.</li>
 *   <li>{@code rejected}: Schema-Fehler ({@code SCHEMA_INVALID: ...}), unbekannter Mandant
 *       ({@code TENANT_UNKNOWN}) oder dieselbe event_id mit abweichendem Inhalt bzw. in einem fremden
 *       Mandanten ({@code EVENT_ID_CONFLICT}).</li>
 * </ul>
 * Ist die event_id nicht lesbar, steht die nil-UUID in der Receipt; der Grund nennt das fehlerhafte Feld.
 */
@Service
@RequiredArgsConstructor
public class EventStoreService {

    public static final String RECEIVER = "company-mcp";
    public static final String REASON_SCHEMA_INVALID = "SCHEMA_INVALID";
    public static final String REASON_EVENT_ID_CONFLICT = "EVENT_ID_CONFLICT";
    public static final String REASON_TENANT_UNKNOWN = "TENANT_UNKNOWN";

    private static final String SQLSTATE_FOREIGN_KEY_VIOLATION = "23503";
    private static final Set<String> TOP_LEVEL_FIELDS =
            Set.of("event_id", "event_type", "occurred_at", "trace_id", "source", "spec_ref", "payload");
    private static final List<String> REQUIRED_FIELDS =
            List.of("event_id", "event_type", "occurred_at", "trace_id", "source", "payload");
    private static final UUID NIL_ID = new UUID(0L, 0L);

    /** Prometheus exportiert den Zähler als sdlc_event_schema_violations_total. */
    public static final String SCHEMA_VIOLATION_METRIC = "sdlc_event_schema_violations";
    private static final Pattern EVENT_TYPE_LABEL = Pattern.compile("[a-z][a-z0-9_.]{0,63}");
    private static final Pattern SOURCE_LABEL = Pattern.compile("[a-z0-9_-]{1,40}");

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final MeterRegistry meterRegistry;
    private final Clock clock = Clock.systemUTC();

    /** Verarbeitet einen eingereichten Umschlag für den Mandanten. */
    public Receipt submit(UUID tenantId, JsonNode body) {
        Instant receivedAt = clock.instant();
        UUID receiptEventId = eventIdOrNil(body);

        String schemaError = schemaError(body);
        if (schemaError != null) {
            recordSchemaViolation(body);
            return Receipt.rejected(receiptEventId, RECEIVER, REASON_SCHEMA_INVALID + ": " + schemaError, receivedAt);
        }

        SdlcEvent event;
        try {
            event = toEvent(body);
        } catch (IllegalArgumentException e) {
            recordSchemaViolation(body);
            return Receipt.rejected(receiptEventId, RECEIVER, REASON_SCHEMA_INVALID + ": " + e.getMessage(), receivedAt);
        }

        String canonical = canonical(body);
        String contentHash = sha256Prefixed(canonical);
        String taskRef = textOrNull(body.get("payload"), "task_ref");

        try {
            Receipt receipt = transactionTemplate.execute(
                    status -> store(tenantId, event, canonical, contentHash, taskRef, receivedAt));
            if (receipt != null && receipt.status() == ReceiptStatus.ACCEPTED) {
                publishAcceptedFollowUp(tenantId, event, body);
            }
            return receipt;
        } catch (PersistenceException e) {
            if (isForeignKeyViolation(e)) {
                // Der Mandant existiert nicht (Fremdschlüssel auf tenant(id)). Nichts wurde gespeichert.
                return Receipt.rejected(event.eventId(), RECEIVER, REASON_TENANT_UNKNOWN, receivedAt);
            }
            throw e;
        }
    }

    /**
     * Zählt abgelehnte Umschläge nach Ereignistyp und Sender. Beide Labels stammen aus dem
     * unvertrauten Body und werden deshalb nur übernommen, wenn sie einem engen Muster entsprechen;
     * sonst steht "unknown". So bleibt die Kardinalität der Zeitreihen begrenzt.
     */
    private void recordSchemaViolation(JsonNode body) {
        String type = labelOrUnknown(textOrNull(body, "event_type"), EVENT_TYPE_LABEL);
        String source = labelOrUnknown(textOrNull(body == null ? null : body.get("source"), "system"), SOURCE_LABEL);
        meterRegistry.counter(SCHEMA_VIOLATION_METRIC, "type", type, "source", source).increment();
    }

    static String labelOrUnknown(String value, Pattern pattern) {
        return value != null && pattern.matcher(value).matches() ? value : "unknown";
    }

    private Receipt store(UUID tenantId, SdlcEvent event, String canonical, String contentHash,
                          String taskRef, Instant receivedAt) {
        tenantContext.activate(tenantId);
        entityManager.createNativeQuery(
                        "SELECT pg_advisory_xact_lock(hashtextextended(CAST(:tenantId AS text), 0))")
                .setParameter("tenantId", tenantId)
                .getSingleResult();
        long sequence = ((Number) entityManager.createNativeQuery(
                        "SELECT COALESCE(MAX(seq), 0) + 1 FROM sdlc_event WHERE tenant_id = :tenantId")
                .setParameter("tenantId", tenantId)
                .getSingleResult()).longValue();
        int inserted = entityManager.createNativeQuery("""
                        INSERT INTO sdlc_event
                            (event_id, tenant_id, seq, event_type, occurred_at, received_at, trace_id,
                             source_system, source_instance, spec_ref, spec_version, spec_checksum,
                             task_ref, content_sha256, envelope)
                        VALUES
                            (:eventId, :tenantId, :seq, :eventType, :occurredAt, :receivedAt, :traceId,
                             :sourceSystem, :sourceInstance, :specRef, :specVersion, :specChecksum,
                             :taskRef, :contentSha256, CAST(:envelope AS jsonb))
                        ON CONFLICT (event_id) DO NOTHING
                        """)
                .setParameter("eventId", event.eventId())
                .setParameter("tenantId", tenantId)
                .setParameter("seq", sequence)
                .setParameter("eventType", event.eventType())
                .setParameter("occurredAt", OffsetDateTime.ofInstant(event.occurredAt(), ZoneOffset.UTC))
                .setParameter("receivedAt", OffsetDateTime.ofInstant(receivedAt, ZoneOffset.UTC))
                .setParameter("traceId", event.traceId())
                .setParameter("sourceSystem", event.source().system())
                .setParameter("sourceInstance", event.source().instance())
                .setParameter("specRef", event.specRef() == null ? null : event.specRef().ref())
                .setParameter("specVersion", event.specRef() == null ? null : event.specRef().version())
                .setParameter("specChecksum", event.specRef() == null ? null : event.specRef().checksum())
                .setParameter("taskRef", taskRef)
                .setParameter("contentSha256", contentHash)
                .setParameter("envelope", canonical)
                .executeUpdate();

        if (inserted == 1) {
            return Receipt.accepted(event.eventId(), RECEIVER, receivedAt);
        }
        List<?> existing = entityManager.createNativeQuery(
                        "SELECT content_sha256 FROM sdlc_event WHERE event_id = CAST(:id AS uuid)")
                .setParameter("id", event.eventId())
                .getResultList();
        if (!existing.isEmpty() && contentHash.equals(existing.getFirst())) {
            return Receipt.duplicate(event.eventId(), RECEIVER, receivedAt);
        }
        // Abweichender Inhalt oder Zeile in einem fremden Mandanten (RLS blendet sie aus).
        return Receipt.rejected(event.eventId(), RECEIVER, REASON_EVENT_ID_CONFLICT, receivedAt);
    }

    /** Ein gespeichertes Ereignis, so wie der Lesepfad es zeigt. */
    public record StoredEvent(UUID eventId, String eventType, Instant receivedAt) {}

    /**
     * Liest ein gespeichertes Ereignis des Mandanten (WS-06, Golden-Path-Schritt 7). RLS blendet Ereignisse
     * anderer Mandanten aus, deshalb gilt für sie dasselbe wie für unbekannte IDs: nicht gefunden.
     */
    public Optional<StoredEvent> find(UUID tenantId, UUID eventId) {
        Optional<StoredEvent> found = transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            List<?> rows = entityManager.createNativeQuery(
                            "SELECT event_type, received_at FROM sdlc_event WHERE event_id = CAST(:id AS uuid)")
                    .setParameter("id", eventId)
                    .getResultList();
            if (rows.isEmpty()) {
                return Optional.<StoredEvent>empty();
            }
            Object[] row = (Object[]) rows.getFirst();
            return Optional.of(new StoredEvent(eventId, (String) row[0], toInstant(row[1])));
        });
        return found == null ? Optional.empty() : found;
    }

    static Instant toInstant(Object receivedAt) {
        if (receivedAt instanceof Instant instant) {
            return instant;
        }
        if (receivedAt instanceof OffsetDateTime odt) {
            return odt.toInstant();
        }
        if (receivedAt instanceof java.sql.Timestamp ts) {
            return ts.toInstant();
        }
        throw new IllegalStateException("received_at hat unerwarteten Typ: " + receivedAt.getClass().getName());
    }

    /** Erkennt eine Fremdschlüsselverletzung (SQLSTATE 23503) in der Ursachenkette. */
    static boolean isForeignKeyViolation(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql && SQLSTATE_FOREIGN_KEY_VIOLATION.equals(sql.getSQLState())) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    // ---- Validierung --------------------------------------------------------

    static String schemaError(JsonNode body) {
        if (body == null || !body.isObject()) {
            return "Body ist kein JSON-Objekt";
        }
        for (var it = body.propertyNames().iterator(); it.hasNext(); ) {
            String name = it.next();
            if (!TOP_LEVEL_FIELDS.contains(name)) {
                return "unbekanntes Feld: " + name;
            }
        }
        for (String required : REQUIRED_FIELDS) {
            if (!body.has(required)) {
                return "Pflichtfeld fehlt: " + required;
            }
        }
        return null;
    }

    SdlcEvent toEvent(JsonNode body) {
        UUID eventId = UUID.fromString(requireText(body, "event_id"));
        String eventType = requireText(body, "event_type");
        Instant occurredAt = OffsetDateTime.parse(requireText(body, "occurred_at")).toInstant();
        String traceId = requireText(body, "trace_id");

        JsonNode source = body.get("source");
        if (source == null || !source.isObject()) {
            throw new IllegalArgumentException("source muss Objekt sein");
        }
        SdlcEvent.Source src = new SdlcEvent.Source(requireText(source, "system"), requireText(source, "instance"));

        SdlcEvent.SpecRef specRef = null;
        JsonNode spec = body.get("spec_ref");
        if (spec != null) {
            if (!spec.isObject()) {
                throw new IllegalArgumentException("spec_ref muss Objekt sein");
            }
            JsonNode version = spec.get("version");
            if (version == null || !version.isIntegralNumber()) {
                throw new IllegalArgumentException("spec_ref.version muss ganzzahlig sein");
            }
            specRef = new SdlcEvent.SpecRef(requireText(spec, "ref"), version.intValue(), requireText(spec, "checksum"));
        }

        JsonNode payloadNode = body.get("payload");
        if (payloadNode == null || !payloadNode.isObject()) {
            throw new IllegalArgumentException("payload muss Objekt sein");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = objectMapper.convertValue(payloadNode, Map.class);

        // Konstruktor des Vertrags prüft Muster (event_type, trace_id, checksum) und wirft IllegalArgumentException.
        return new SdlcEvent(eventId, eventType, occurredAt, traceId, src, specRef, payload);
    }

    private static String requireText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isString() || value.stringValue().isEmpty()) {
            throw new IllegalArgumentException(field + " fehlt oder ist kein Text");
        }
        return value.stringValue();
    }

    private void publishAcceptedFollowUp(UUID tenantId, SdlcEvent event, JsonNode body) {
        JsonNode payload = body.get("payload");
        switch (event.eventType()) {
            case "release.deployed" -> {
                String releaseId = textOrNull(payload, "release_id");
                if (releaseId != null && !releaseId.isBlank()) {
                    eventPublisher.publishEvent(
                            new ReleaseDeployedStoredEvent(tenantId, releaseId.trim(), event.eventId()));
                }
            }
            case "model.changed" -> {
                String alias = textOrNull(payload, "alias");
                String oldModel = textOrNull(payload, "old_model_id");
                String newModel = textOrNull(payload, "new_model_id");
                String targetRef = composeModelTargetRef(alias, oldModel, newModel);
                eventPublisher.publishEvent(
                        new RegressionTriggerStoredEvent(tenantId, event.eventId(), "model.changed", targetRef));
            }
            case "skill.publish_requested" -> {
                String skillName = textOrNull(payload, "skill_name");
                String version = textOrNull(payload, "proposed_version");
                String submissionKey = textOrNull(payload, "submission_key");
                String targetRef = composeSkillTargetRef(skillName, version, submissionKey);
                eventPublisher.publishEvent(new RegressionTriggerStoredEvent(
                        tenantId, event.eventId(), "skill.publish_requested", targetRef));
            }
            case "incident.closed" -> {
                String explicitSpecRef = event.specRef() != null
                        ? event.specRef().ref()
                        : textOrNull(payload, "spec_ref");
                eventPublisher.publishEvent(new IncidentClosedStoredEvent(
                        tenantId, event.eventId(), event.traceId(), explicitSpecRef, event.payload()));
            }
            default -> {
            }
        }
    }

    private static String composeModelTargetRef(String alias, String oldModel, String newModel) {
        String a = alias != null && !alias.isBlank() ? alias.trim() : "model";
        String o = oldModel != null && !oldModel.isBlank() ? oldModel.trim() : "?";
        String n = newModel != null && !newModel.isBlank() ? newModel.trim() : "?";
        return truncateTargetRef(a + ":" + o + "->" + n);
    }

    private static String composeSkillTargetRef(String skillName, String version, String submissionKey) {
        if (skillName != null && !skillName.isBlank()) {
            String ver = version != null && !version.isBlank() ? "@" + version.trim() : "";
            return truncateTargetRef(skillName.trim() + ver);
        }
        return truncateTargetRef(submissionKey != null && !submissionKey.isBlank()
                ? submissionKey.trim()
                : "skill.publish_requested");
    }

    private static String truncateTargetRef(String value) {
        return value.length() <= 256 ? value : value.substring(0, 256);
    }

    private static String textOrNull(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        return value != null && value.isString() ? value.stringValue() : null;
    }

    private static UUID eventIdOrNil(JsonNode body) {
        if (body == null || !body.isObject()) {
            return NIL_ID;
        }
        JsonNode id = body.get("event_id");
        if (id == null || !id.isString()) {
            return NIL_ID;
        }
        try {
            return UUID.fromString(id.stringValue());
        } catch (IllegalArgumentException e) {
            return NIL_ID;
        }
    }

    // ---- Kanonisierung und Hash ---------------------------------------------

    /**
     * Kanonische JSON-Form: Objektschlüssel sortiert, ohne Leerzeichen, UTF-8.
     * Dieselbe Regel gilt für integrity.hash in sdlc-evidence/v1.
     */
    String canonical(JsonNode node) {
        if (node.isObject()) {
            TreeMap<String, JsonNode> sorted = new TreeMap<>();
            node.properties().forEach(e -> sorted.put(e.getKey(), e.getValue()));
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<String, JsonNode> e : sorted.entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                sb.append(objectMapper.writeValueAsString(e.getKey())).append(':').append(canonical(e.getValue()));
            }
            return sb.append('}').toString();
        }
        if (node.isArray()) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < node.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(canonical(node.get(i)));
            }
            return sb.append(']').toString();
        }
        return node.toString();
    }

    static String sha256Prefixed(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return "sha256:" + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 nicht verfügbar", e);
        }
    }
}
