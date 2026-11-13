package de.papplic.ccr.evidence;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

/**
 * Kanonische JSON-Form und Hash fuer sdlc-evidence/v1 (WS-06 T6).
 *
 * <p>Entspricht {@code json.dumps(doc, sort_keys=True, separators=(',', ':'), ensure_ascii=False)} in Python,
 * der Referenz in {@code sdlc_contracts/evidence_cli.py}. Der Hash ist SHA-256 ueber die UTF-8-Bytes,
 * Praefix {@code sha256:}.
 *
 * <p>Abweichung: Schluessel werden nach UTF-16-Reihenfolge sortiert, Python nach Codepunkt. Fuer die
 * ASCII-Schluessel des Vertrags ist das identisch.
 */
public final class EvidenceCanonicalJson {

    private EvidenceCanonicalJson() {}

    public static String write(Object value) {
        StringBuilder sb = new StringBuilder();
        append(value, sb);
        return sb.toString();
    }

    public static String sha256Prefixed(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return "sha256:" + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 nicht verfuegbar", e);
        }
    }

    private static void append(Object value, StringBuilder sb) {
        if (value == null) {
            sb.append("null");
        } else if (value instanceof String s) {
            appendString(s, sb);
        } else if (value instanceof Boolean b) {
            sb.append(b.booleanValue() ? "true" : "false");
        } else if (value instanceof Integer || value instanceof Long) {
            sb.append(value);
        } else if (value instanceof Double d) {
            sb.append(pythonFloat(d));
        } else if (value instanceof Map<?, ?> map) {
            TreeMap<String, Object> sorted = new TreeMap<>();
            map.forEach((k, v) -> sorted.put((String) k, v));
            sb.append('{');
            boolean first = true;
            for (Map.Entry<String, Object> entry : sorted.entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                appendString(entry.getKey(), sb);
                sb.append(':');
                append(entry.getValue(), sb);
            }
            sb.append('}');
        } else if (value instanceof Collection<?> items) {
            sb.append('[');
            boolean first = true;
            for (Object item : items) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                append(item, sb);
            }
            sb.append(']');
        } else {
            throw new IllegalArgumentException("nicht kanonisierbarer Typ: " + value.getClass().getName());
        }
    }

    /** Gleiche Darstellung wie Python {@code repr(float)} im JSON-Dump. */
    static String pythonFloat(double d) {
        if (!Double.isFinite(d)) {
            throw new IllegalArgumentException("NaN und Unendlich sind im Nachweis nicht zulaessig");
        }
        if (d == 0.0) {
            return (1.0 / d < 0) ? "-0.0" : "0.0";
        }
        BigDecimal bd = new BigDecimal(Double.toString(d)).stripTrailingZeros();
        int exponent = bd.precision() - bd.scale() - 1;
        if (exponent >= -4 && exponent < 16) {
            String plain = bd.toPlainString();
            return plain.contains(".") ? plain : plain + ".0";
        }
        String digits = bd.unscaledValue().abs().toString();
        String mantissa = digits.length() > 1 ? digits.charAt(0) + "." + digits.substring(1) : digits;
        int absExponent = Math.abs(exponent);
        return (d < 0 ? "-" : "") + mantissa + "e" + (exponent < 0 ? "-" : "+")
                + (absExponent < 10 ? "0" : "") + absExponent;
    }

    /** Wie Python json.dumps mit ensure_ascii=False: nur die Steuerzeichen werden escaped. */
    private static void appendString(String s, StringBuilder sb) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }
}
