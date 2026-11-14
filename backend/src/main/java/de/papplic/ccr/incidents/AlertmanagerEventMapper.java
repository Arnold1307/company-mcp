package de.papplic.ccr.incidents;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Übersetzt einen Alertmanager-Alert in ein sdlc-event/v1-Objekt (WS-23 T4, Spec A-4).
 *
 * <ul>
 *   <li>{@code event_type}: {@code alert.firing} bzw. {@code alert.resolved}.</li>
 *   <li>{@code event_id}: {@code UUID.nameUUIDFromBytes(fingerprint + status + startsAt)}, damit Wiederholungen
 *       derselben Meldung dedupliziert werden.</li>
 *   <li>{@code occurred_at}: {@code startsAt} while firing; {@code endsAt} once resolved.</li>
 *   <li>{@code trace_id}: MD5 des fingerprint als 32 Kleinbuchstaben.</li>
 *   <li>Kein {@code spec_ref}: Alertmanager kennt keine Spec.</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
class AlertmanagerEventMapper {

    static final String SOURCE_SYSTEM = "alertmanager";
    static final String FALLBACK_INSTANCE = "alertmanager";

    private final ObjectMapper objectMapper;

    /**
     * @param alert          ein Eintrag aus {@code alerts[]}
     * @param envelopeStatus {@code status} des Alertmanager-Umschlags, nur Rückfall, falls der Alert keinen hat
     * @throws IllegalArgumentException wenn Pflichtfelder fehlen oder der Status unbekannt ist
     */
    JsonNode toEvent(JsonNode alert, String envelopeStatus) {
        String status = textOrDefault(alert, "status", envelopeStatus);
        if (status == null) {
            throw new IllegalArgumentException("Alert ohne status");
        }
        String eventType = switch (status) {
            case "firing" -> "alert.firing";
            case "resolved" -> "alert.resolved";
            default -> throw new IllegalArgumentException("unbekannter Alert-Status: " + status);
        };
        String fingerprint = requireText(alert, "fingerprint");
        String startsAt = requireText(alert, "startsAt");
        String endsAt = "resolved".equals(status) ? requireText(alert, "endsAt") : null;
        String occurredAt = endsAt == null ? startsAt : endsAt;

        JsonNode labels = alert.get("labels");
        String alertname = label(labels, "alertname");
        String service = label(labels, "service");
        String severity = label(labels, "severity");
        String instance = label(labels, "instance");

        ObjectNode event = objectMapper.createObjectNode();
        event.put("event_id", UUID.nameUUIDFromBytes((fingerprint + status + startsAt).getBytes(StandardCharsets.UTF_8))
                .toString());
        event.put("event_type", eventType);
        event.put("occurred_at", occurredAt);
        event.put("trace_id", md5Hex(fingerprint));

        ObjectNode source = event.putObject("source");
        source.put("system", SOURCE_SYSTEM);
        source.put("instance", instance == null ? FALLBACK_INSTANCE : instance);

        ObjectNode payload = event.putObject("payload");
        payload.put("alertname", alertname);
        payload.put("service", service);
        payload.put("severity", severity);
        payload.put("fingerprint", fingerprint);
        payload.put("starts_at", startsAt);
        if (endsAt != null) {
            payload.put("ends_at", endsAt);
        }
        return event;
    }

    private static String requireText(JsonNode node, String field) {
        String value = textOrDefault(node, field, null);
        if (value == null) {
            throw new IllegalArgumentException("Alert ohne " + field);
        }
        return value;
    }

    private static String textOrDefault(JsonNode node, String field, String fallback) {
        JsonNode value = node == null ? null : node.get(field);
        return value != null && value.isString() && !value.stringValue().isEmpty() ? value.stringValue() : fallback;
    }

    private static String label(JsonNode labels, String name) {
        return labels == null || !labels.isObject() ? null : textOrDefault(labels, name, null);
    }

    static String md5Hex(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 nicht verfügbar", e);
        }
    }
}
