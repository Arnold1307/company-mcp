package de.papplic.ccr.gateway;

import de.papplic.ccr.models.DataClassification;

import java.util.Locale;
import java.util.Map;

/**
 * Maps WS-03 header values ({@code X-SDLC-Data-Class}) onto {@link DataClassification}.
 * Missing or blank header defaults to {@link DataClassification#CONFIDENTIAL} (vertraulich).
 */
public final class GatewayDataClass {

    private static final Map<String, DataClassification> ALIASES = Map.ofEntries(
            Map.entry("oeffentlich", DataClassification.PUBLIC),
            Map.entry("öffentlich", DataClassification.PUBLIC),
            Map.entry("public", DataClassification.PUBLIC),
            Map.entry("intern", DataClassification.INTERNAL),
            Map.entry("internal", DataClassification.INTERNAL),
            Map.entry("vertraulich", DataClassification.CONFIDENTIAL),
            Map.entry("confidential", DataClassification.CONFIDENTIAL),
            Map.entry("personenbezogen", DataClassification.RESTRICTED),
            Map.entry("restricted", DataClassification.RESTRICTED)
    );

    private GatewayDataClass() {
    }

    public static DataClassification parseHeader(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            return DataClassification.CONFIDENTIAL;
        }
        String key = headerValue.trim().toLowerCase(Locale.ROOT);
        DataClassification mapped = ALIASES.get(key);
        if (mapped != null) {
            return mapped;
        }
        return DataClassification.parse(headerValue);
    }
}
