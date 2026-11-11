package de.papplic.ccr.gateway;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * W3C trace_id helpers (32 lowercase hex).
 */
final class TraceIds {

    private static final Pattern TRACEPARENT = Pattern.compile(
            "^[0-9a-fA-F]{2}-([0-9a-fA-F]{32})-[0-9a-fA-F]{16}-[0-9a-fA-F]{2}$");
    private static final Pattern TRACE_ID = Pattern.compile("^[0-9a-f]{32}$");

    private TraceIds() {
    }

    /**
     * Prefer {@code traceparent}; else a bare 32-hex header; else a new random id.
     */
    static String resolve(String traceparent, String traceIdHeader) {
        if (traceparent != null && !traceparent.isBlank()) {
            Matcher m = TRACEPARENT.matcher(traceparent.trim());
            if (m.matches()) {
                return m.group(1).toLowerCase(Locale.ROOT);
            }
        }
        if (traceIdHeader != null && !traceIdHeader.isBlank()) {
            String candidate = traceIdHeader.trim().toLowerCase(Locale.ROOT);
            if (TRACE_ID.matcher(candidate).matches()) {
                return candidate;
            }
        }
        return random();
    }

    static String random() {
        return UUID.randomUUID().toString().replace("-", "").toLowerCase(Locale.ROOT);
    }
}
