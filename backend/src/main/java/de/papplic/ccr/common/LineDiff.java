package de.papplic.ccr.common;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class LineDiff {
    private LineDiff() {}

    public enum Kind { SAME, ADDED, REMOVED }

    public record Line(Kind kind, String text) {
        public String unified() {
            return (kind == Kind.ADDED ? "+" : kind == Kind.REMOVED ? "-" : " ") + text;
        }
    }

    static final int MAX_CELLS = 4_000_000;

    static String[] lines(String s) {
        if (s == null || s.isEmpty()) return new String[0];
        String n = s.replace("\r\n", "\n").replace('\r', '\n');
        if (n.endsWith("\n")) n = n.substring(0, n.length() - 1);
        return n.split("\n", -1);
    }

    public static List<Line> diff(String a, String b) {
        String[] x = lines(a), y = lines(b);
        List<Line> out = new ArrayList<>();
        if ((long) x.length * y.length > MAX_CELLS) {
            Arrays.stream(x).forEach(t -> out.add(new Line(Kind.REMOVED, t)));
            Arrays.stream(y).forEach(t -> out.add(new Line(Kind.ADDED, t)));
            return out;
        }
        int n = x.length, m = y.length;
        int[][] l = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                l[i][j] = x[i].equals(y[j]) ? l[i + 1][j + 1] + 1 : Math.max(l[i + 1][j], l[i][j + 1]);
            }
        }
        int i = 0, j = 0;
        while (i < n && j < m) {
            if (x[i].equals(y[j])) { out.add(new Line(Kind.SAME, x[i])); i++; j++; }
            else if (l[i + 1][j] >= l[i][j + 1]) { out.add(new Line(Kind.REMOVED, x[i])); i++; }
            else { out.add(new Line(Kind.ADDED, y[j])); j++; }
        }
        while (i < n) out.add(new Line(Kind.REMOVED, x[i++]));
        while (j < m) out.add(new Line(Kind.ADDED, y[j++]));
        return out;
    }

    public static String unified(String path, String a, String b) {
        StringBuilder sb = new StringBuilder("--- ").append(path);
        for (Line l : diff(a, b)) {
            if (l.kind() != Kind.SAME) sb.append('\n').append(l.unified());
        }
        return sb.toString();
    }
}
