package de.papplic.ccr.metrics;

import java.time.Instant;

/**
 * Ein für die DORA-Kennzahlen relevantes Ereignis aus {@code sdlc_event} (WS-22 A-7).
 *
 * <p>Enthält nur die Felder, die die Berechnung braucht. {@code specRef} und {@code specVersion}
 * stammen aus dem Umschlag ({@code spec_ref}), nicht aus dem Payload.
 */
public record DeliveryEvent(String eventType, Instant occurredAt, String specRef, Integer specVersion) {}
