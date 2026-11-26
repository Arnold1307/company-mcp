package de.papplic.ccr.models;

import java.util.UUID;

/**
 * Wird nach dem Speichern einer Modellfreigabe veröffentlicht. Zwischenspeicher, die Freigaben
 * auswerten (z. B. die Alias-Auflösung), leeren ihre Einträge daraufhin auf dieser Instanz.
 */
public record ModelFreigabeGeaendertEvent(UUID tenantId, String modelId) {}
