package de.papplic.ccr.incidents;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;

/**
 * Übersetzt einen generischen Incident-Abschluss ({@code POST /api/v1/incidents/closed})
 * in einen {@code sdlc-event/v1}-Umschlag vom Typ {@code incident.closed} (WS-10 A-1, A-2).
 */
@Component
@RequiredArgsConstructor
class IncidentClosedMapper {

    static final String EVENT_TYPE = "incident.closed";
    static final String DEFAULT_SYSTEM = "company-mcp";
    static final String DEFAULT_INSTANCE = "incident-webhook";
    private static final Set<String> ALLOWED_SEVERITIES =
            Set.of("P1", "P2", "P3", "P4", "critical", "high", "medium", "low");

    private final ObjectMapper objectMapper;

    JsonNode toEvent(UUID tenantId, JsonNode body) {
        if (body == null || !body.isObject()) {
            throw new IllegalArgumentException("Request-Body muss ein JSON-Objekt sein.");
        }
        String incidentId = requireText(body, "incident_id");
        String severity = requireText(body, "severity");
        if (!ALLOWED_SEVERITIES.contains(severity)) {
            throw new IllegalArgumentException("ungültige severity: " + severity);
        }
        String summary = requireText(body, "summary");
        String ursache = requireText(body, "ursache");
        String service = requireText(body, "betroffener_dienst");

        JsonNode lehrenNode = body.get("lehren");
        if (lehrenNode == null || !lehrenNode.isArray() || lehrenNode.isEmpty()) {
            throw new IllegalArgumentException("lehren muss mindestens einen Eintrag enthalten.");
        }

        UUID eventId = resolveEventId(tenantId, incidentId, optionalText(body, "event_id"));
        String occurredAt = resolveTimestamp(optionalText(body, "occurred_at"));
        String traceId = resolveTraceId(incidentId, optionalText(body, "trace_id"));

        ObjectNode event = objectMapper.createObjectNode();
        event.put("event_id", eventId.toString());
        event.put("event_type", EVENT_TYPE);
        event.put("occurred_at", occurredAt);
        event.put("trace_id", traceId);

        ObjectNode source = event.putObject("source");
        source.put("system", firstNonBlank(optionalText(body, "source_system"), DEFAULT_SYSTEM));
        source.put("instance", firstNonBlank(optionalText(body, "source_instance"), DEFAULT_INSTANCE));

        String specRef = optionalText(body, "spec_ref");
        String specChecksum = optionalText(body, "spec_checksum");
        JsonNode specVersion = body.get("spec_version");
        if (specRef != null && specVersion != null && specVersion.isIntegralNumber()
                && specVersion.intValue() >= 1 && specChecksum != null) {
            ObjectNode specNode = event.putObject("spec_ref");
            specNode.put("ref", specRef);
            specNode.put("version", specVersion.intValue());
            specNode.put("checksum", specChecksum);
        }

        ObjectNode payload = event.putObject("payload");
        payload.put("incident_id", incidentId);
        payload.put("severity", severity);
        payload.put("summary", summary);
        payload.put("ursache", ursache);
        ArrayNode lehren = payload.putArray("lehren");
        for (JsonNode entry : lehrenNode) {
            if (entry == null || !entry.isString() || entry.stringValue().isBlank()) {
                throw new IllegalArgumentException("lehren darf keine leeren Einträge enthalten.");
            }
            lehren.add(entry.stringValue().trim());
        }
        payload.put("betroffener_dienst", service);

        copyIfPresent(payload, "release_id", optionalText(body, "release_id"));
        copyIfPresent(payload, "spec_ref", specRef);
        copyIfPresent(payload, "ticket_url", optionalText(body, "ticket_url"));
        copyIfPresent(payload, "behebung", optionalText(body, "behebung"));
        return event;
    }

    private static UUID resolveEventId(UUID tenantId, String incidentId, String raw) {
        if (raw != null) {
            try {
                return UUID.fromString(raw);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("event_id ist keine gültige UUID.");
            }
        }
        String seed = EVENT_TYPE + ":" + tenantId + ":" + incidentId;
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }

    private static String resolveTimestamp(String raw) {
        if (raw == null) {
            return Instant.now().toString();
        }
        try {
            return OffsetDateTime.parse(raw).toInstant().toString();
        } catch (Exception e) {
            throw new IllegalArgumentException("occurred_at ist kein gültiger ISO-Zeitstempel.");
        }
    }

    private static String resolveTraceId(String incidentId, String raw) {
        if (raw != null && raw.matches("^[0-9a-f]{32}$")) {
            return raw;
        }
        if (raw != null) {
            throw new IllegalArgumentException("trace_id muss 32 Kleinbuchstaben-Hex sein.");
        }
        return md5Hex("incident:" + incidentId);
    }

    private static void copyIfPresent(ObjectNode target, String field, String value) {
        if (value != null) {
            target.put(field, value);
        }
    }

    private static String requireText(JsonNode node, String field) {
        String value = optionalText(node, field);
        if (value == null) {
            throw new IllegalArgumentException("Pflichtfeld fehlt oder ist leer: " + field);
        }
        return value;
    }

    private static String optionalText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isString() && !value.stringValue().isBlank()
                ? value.stringValue().trim()
                : null;
    }

    private static String firstNonBlank(String primary, String fallback) {
        return primary != null && !primary.isBlank() ? primary : fallback;
    }

    private static String md5Hex(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 nicht verfügbar", e);
        }
    }
}
