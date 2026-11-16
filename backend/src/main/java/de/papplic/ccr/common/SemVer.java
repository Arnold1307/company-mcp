package de.papplic.ccr.common;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record SemVer(int major, int minor, int patch, String pre) implements Comparable<SemVer> {

    private static final Pattern P = Pattern.compile(
            "^(0|[1-9]\\d*)\\.(0|[1-9]\\d*)\\.(0|[1-9]\\d*)(?:-([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?$");

    public static SemVer parse(String raw) {
        if (raw == null) throw invalid("");
        Matcher m = P.matcher(raw.strip());
        if (!m.matches() || !raw.equals(raw.strip())) throw invalid(raw);
        return new SemVer(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)),
                Integer.parseInt(m.group(3)), m.group(4));
    }

    private static BadInputException invalid(String raw) {
        return new BadInputException("INVALID_VERSION",
                "Ungültige Version „" + raw + "“. Erwartet wird das Format MAJOR.MINOR.PATCH, z. B. 2.3.1 oder 2.4.0-beta.1.");
    }

    public boolean isPrerelease() {
        return pre != null;
    }

    public static SkillEnums.ChangeKind kindOfChange(SemVer from, SemVer to) {
        int c = to.compareTo(from);
        if (c == 0) return SkillEnums.ChangeKind.NONE;
        if (c < 0) return SkillEnums.ChangeKind.DOWNGRADE;
        if (to.major != from.major) return SkillEnums.ChangeKind.MAJOR;
        if (to.minor != from.minor) return SkillEnums.ChangeKind.MINOR;
        return SkillEnums.ChangeKind.PATCH;
    }

    @Override
    public int compareTo(SemVer o) {
        int c = Integer.compare(major, o.major);
        if (c != 0) return c;
        c = Integer.compare(minor, o.minor);
        if (c != 0) return c;
        c = Integer.compare(patch, o.patch);
        if (c != 0) return c;
        if (pre == null && o.pre == null) return 0;
        if (pre == null) return 1;
        if (o.pre == null) return -1;
        String[] a = pre.split("\\."), b = o.pre.split("\\.");
        for (int i = 0; i < Math.min(a.length, b.length); i++) {
            boolean an = a[i].chars().allMatch(Character::isDigit);
            boolean bn = b[i].chars().allMatch(Character::isDigit);
            int r;
            if (an && bn) r = Long.compare(Long.parseLong(a[i]), Long.parseLong(b[i]));
            else if (an) r = -1;
            else if (bn) r = 1;
            else r = a[i].compareTo(b[i]);
            if (r != 0) return r;
        }
        return Integer.compare(a.length, b.length);
    }

    @Override
    public String toString() {
        return major + "." + minor + "." + patch + (pre == null ? "" : "-" + pre);
    }
}
