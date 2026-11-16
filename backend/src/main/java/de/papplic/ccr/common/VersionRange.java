package de.papplic.ccr.common;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class VersionRange {

    private enum Kind { EXACT, TILDE, CARET }

    private static final Pattern P = Pattern.compile("^([~^]?)(0|[1-9]\\d*)\\.(0|[1-9]\\d*)(?:\\.(0|[1-9]\\d*))?$");

    private final Kind kind;
    private final String raw;
    private final SemVer lower;
    private final SemVer upper;

    private VersionRange(Kind kind, String raw, SemVer lower, SemVer upper) {
        this.kind = kind;
        this.raw = raw;
        this.lower = lower;
        this.upper = upper;
    }

    public static VersionRange parse(String raw) {
        if (raw == null) throw invalid("");
        String s = raw.strip();
        if (!s.isEmpty() && Character.isDigit(s.charAt(0))) {
            return exact(SemVer.parse(s));
        }
        Matcher m = P.matcher(s);
        if (!m.matches() || m.group(1).isEmpty()) throw invalid(raw);
        int major = Integer.parseInt(m.group(2));
        int minor = Integer.parseInt(m.group(3));
        int patch = m.group(4) == null ? 0 : Integer.parseInt(m.group(4));
        SemVer lower = new SemVer(major, minor, patch, null);
        SemVer upper;
        if ("~".equals(m.group(1))) {
            upper = new SemVer(major, minor + 1, 0, null);
            return new VersionRange(Kind.TILDE, s, lower, upper);
        }
        if (major > 0) upper = new SemVer(major + 1, 0, 0, null);
        else if (minor > 0) upper = new SemVer(0, minor + 1, 0, null);
        else upper = new SemVer(0, 0, patch + 1, null);
        return new VersionRange(Kind.CARET, s, lower, upper);
    }

    public static VersionRange exact(SemVer v) {
        return new VersionRange(Kind.EXACT, v.toString(), v, null);
    }

    public static VersionRange caretOf(SemVer v) {
        return parse("^" + v.major() + "." + v.minor());
    }

    private static BadInputException invalid(String raw) {
        return new BadInputException("INVALID_RANGE",
                "Ungültiger Versionsbereich „" + raw + "“. Erlaubt: 3.0.0 (exakt), ~1.8 (nur Patches), ^2.3 (Minor und Patch).");
    }

    public boolean isExact() {
        return kind == Kind.EXACT;
    }

    public boolean matches(SemVer v, boolean includePrerelease) {
        if (kind == Kind.EXACT) return v.equals(lower);
        if (v.isPrerelease() && !includePrerelease) return false;
        SemVer core = new SemVer(v.major(), v.minor(), v.patch(), null);
        return core.compareTo(lower) >= 0 && core.compareTo(upper) < 0
                && !(v.isPrerelease() && core.equals(lower));
    }

    @Override
    public String toString() { return raw; }

    @Override
    public boolean equals(Object o) { return o instanceof VersionRange r && r.raw.equals(raw); }

    @Override
    public int hashCode() { return raw.hashCode(); }
}
