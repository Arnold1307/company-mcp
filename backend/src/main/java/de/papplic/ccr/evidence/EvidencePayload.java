package de.papplic.ccr.evidence;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Typisierter Zugriff auf {@link EvidenceEvent#payload()}; Fehler nennen Ereignistyp und -ID. */
final class EvidencePayload {

    private EvidencePayload() {}

    static String requireText(EvidenceEvent event, String key) {
        String value = optionalText(event, key);
        if (value == null || value.isEmpty()) {
            throw invalid(event, "payload." + key + " fehlt oder ist kein Text");
        }
        return value;
    }

    static String optionalText(EvidenceEvent event, String key) {
        return event.payload().get(key) instanceof String s ? s : null;
    }

    static double requireNumber(EvidenceEvent event, String key) {
        if (event.payload().get(key) instanceof Number n) {
            return n.doubleValue();
        }
        throw invalid(event, "payload." + key + " fehlt oder ist keine Zahl");
    }

    static List<String> stringList(EvidenceEvent event, String key) {
        List<String> values = new ArrayList<>();
        if (event.payload().get(key) instanceof List<?> items) {
            for (Object item : items) {
                values.add(String.valueOf(item));
            }
        }
        return values;
    }

    static List<Map<?, ?>> mapList(EvidenceEvent event, String key) {
        List<Map<?, ?>> maps = new ArrayList<>();
        Object raw = event.payload().get(key);
        if (raw == null) {
            return maps;
        }
        if (!(raw instanceof List<?> items)) {
            throw invalid(event, "payload." + key + " ist keine Liste");
        }
        for (Object item : items) {
            if (!(item instanceof Map<?, ?> map)) {
                throw invalid(event, "payload." + key + " enthaelt kein Objekt");
            }
            maps.add(map);
        }
        return maps;
    }

    static Map<?, ?> requireMap(EvidenceEvent event, String key) {
        if (event.payload().get(key) instanceof Map<?, ?> map) {
            return map;
        }
        throw invalid(event, "payload." + key + " fehlt oder ist kein Objekt");
    }

    static int intValue(Map<?, ?> map, String key, EvidenceEvent event) {
        if (map.get(key) instanceof Number n) {
            return n.intValue();
        }
        throw invalid(event, "findings." + key + " fehlt oder ist keine Zahl");
    }

    static String mapText(Map<?, ?> map, String key, EvidenceEvent event) {
        if (map.get(key) instanceof String s && !s.isEmpty()) {
            return s;
        }
        throw new IllegalArgumentException((event == null ? "" : event.eventId() + ": ") + key + " fehlt oder ist kein Text");
    }

    static IllegalArgumentException invalid(EvidenceEvent event, String message) {
        return new IllegalArgumentException(event.eventType() + " " + event.eventId() + ": " + message);
    }

    static void requireNonBlank(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " fehlt");
        }
    }
}
