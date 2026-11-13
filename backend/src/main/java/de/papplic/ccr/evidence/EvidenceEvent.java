package de.papplic.ccr.evidence;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Ein gespeichertes sdlc-event/v1 als Eingabe des Nachweis-Builders (WS-06 T6).
 *
 * <p>Enthaelt nur die Umschlagfelder, die der Builder braucht. {@code payload} ist der fachliche Teil
 * des Ereignisses; welche Schluessel die Builder liest, steht in {@link EvidenceBuilder}.
 */
public record EvidenceEvent(UUID eventId, String eventType, Instant occurredAt, String traceId,
                            SpecRef specRef, Map<String, Object> payload) {

    public EvidenceEvent {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(traceId, "traceId");
        payload = payload == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(payload));
    }

    /** Spezifikationsbezug des Umschlags (spec_ref); null, wenn das Ereignis keiner Spec zugeordnet ist. */
    public record SpecRef(String ref, int version, String checksum) {}
}
