package de.papplic.ccr.evidence;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lesbare HTML-Seite zu einem Nachweis (WS-06 T7, Spec A-4). Rendert aus dem gespeicherten JSON.
 *
 * <p>Die Ausgabe ist wohlgeformtes XHTML: {@code <!DOCTYPE html>}, selbstschließende Tags, UTF-8 mit
 * Umlauten als Zeichen. Jeder Wert läuft durch {@link #esc}, das nur die Markup-Zeichen ersetzt
 * (Spring-{@code HtmlUtils} würde Umlaute als benannte Entities schreiben, die XML nicht kennt).
 * Die Seite ist eigenständig (Stil inline, keine externen Ressourcen) und enthält, wie der Nachweis
 * selbst, nur Hashes und Metadaten (A-7).
 */
final class EvidenceHtmlRenderer {

    private static final String EMPTY = "–";

    private static final String STYLE = """
            :root { color-scheme: light dark; --ok: #1a7f37; --warn: #9a6700; --line: #8c959f; }
            body { font-family: system-ui, sans-serif; margin: 0 auto; padding: 16px; max-width: 980px; line-height: 1.45; }
            h1 { font-size: 1.5rem; }
            h2 { font-size: 1.15rem; margin-top: 1.6rem; border-bottom: 1px solid var(--line); padding-bottom: 2px; }
            table { border-collapse: collapse; width: 100%; margin: .5rem 0 1rem; font-size: .92rem; }
            th, td { border: 1px solid var(--line); padding: 4px 6px; text-align: left; vertical-align: top; word-break: break-word; }
            th { width: 28%; font-weight: 600; }
            .badge { display: inline-block; padding: 2px 10px; border-radius: 4px; color: #fff; font-weight: 600; }
            .complete { background: var(--ok); }
            .with_gaps { background: var(--warn); }
            code { font-family: ui-monospace, monospace; font-size: .85rem; word-break: break-all; }
            .muted { color: #57606a; font-size: .85rem; }
            """;

    private EvidenceHtmlRenderer() {}

    static String render(JsonNode doc) {
        JsonNode release = doc.get("release");
        String status = str(doc, "status");
        StringBuilder b = new StringBuilder();

        b.append("<!DOCTYPE html>\n<html lang=\"de\">\n<head>\n")
                .append("<meta charset=\"UTF-8\"/>\n")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"/>\n")
                .append("<title>Nachweis ").append(esc(str(release, "id"))).append("</title>\n")
                .append("<style>\n").append(STYLE).append("</style>\n")
                .append("</head>\n<body>\n");

        b.append("<h1>Nachweis zum Release ").append(esc(str(release, "id"))).append("</h1>\n");
        b.append("<p><span class=\"badge ").append(esc(status)).append("\">")
                .append(esc(statusLabel(status))).append("</span> Revision ")
                .append(esc(str(release, "revision"))).append("</p>\n");

        b.append("<h2>Release</h2>\n<table>\n");
        row(b, "Umgebung", str(release, "environment"));
        JsonNode range = release == null ? null : release.get("commit_range");
        row(b, "Commit-Bereich", str(range, "from") + " bis " + str(range, "to"));
        row(b, "Erstellt am", str(release, "built_at"));
        row(b, "Erstellt von", str(release, "built_by"));
        b.append("</table>\n");

        appendGaps(b, doc);
        appendSpecs(b, doc);
        appendChanges(b, doc);
        appendAiUsage(b, doc);
        appendKnowledge(b, doc);

        JsonNode integrity = doc.get("integrity");
        b.append("<h2>Integrität</h2>\n<table>\n");
        row(b, "Hash-Verfahren", str(integrity, "hash_algorithm"));
        row(b, "Hash", str(integrity, "hash"));
        row(b, "Vorheriger Hash", str(integrity, "previous_hash"));
        b.append("</table>\n");
        b.append("<p class=\"muted\">Der Nachweis enthält nur Hashes und Metadaten. "
                + "Die rechtliche Bewertung obliegt dem Menschen.</p>\n");
        b.append("</body>\n</html>\n");
        return b.toString();
    }

    private static void appendGaps(StringBuilder b, JsonNode doc) {
        b.append("<h2>Lücken</h2>\n");
        List<JsonNode> gaps = items(doc, "gaps");
        if (gaps.isEmpty()) {
            b.append("<p>Keine Lücken.</p>\n");
            return;
        }
        table(b, List.of("Code", "Gegenstand", "Grund"), gaps.stream()
                .map(g -> List.of(str(g, "code"), str(g, "subject"), str(g, "reason")))
                .toList());
    }

    private static void appendSpecs(StringBuilder b, JsonNode doc) {
        b.append("<h2>Spezifikationen</h2>\n");
        List<JsonNode> specs = items(doc, "specs");
        if (specs.isEmpty()) {
            b.append("<p>Keine Spezifikation im Nachweis.</p>\n");
            return;
        }
        for (JsonNode spec : specs) {
            b.append("<h3>").append(esc(str(spec, "ref"))).append(" v").append(esc(str(spec, "version"))).append("</h3>\n");
            b.append("<p>Prüfsumme <code>").append(esc(str(spec, "checksum"))).append("</code></p>\n");
            List<List<String>> approvals = items(spec, "approvals").stream()
                    .map(a -> List.of(str(a, "gate"), str(a, "by"), str(a, "at")))
                    .toList();
            table(b, List.of("Gate", "Freigebend", "Zeitpunkt"), approvals.isEmpty() ? List.of(List.of("–", "–", "–")) : approvals);
            List<List<String>> criteria = items(spec, "criteria").stream()
                    .map(c -> List.of(str(c, "id"), str(c, "text"), joined(c.get("evidence"))))
                    .toList();
            table(b, List.of("Kriterium", "Text", "Belege"), criteria.isEmpty() ? List.of(List.of("–", "–", "–")) : criteria);
        }
    }

    private static void appendChanges(StringBuilder b, JsonNode doc) {
        b.append("<h2>Änderungen</h2>\n");
        List<JsonNode> changes = items(doc, "changes");
        if (changes.isEmpty()) {
            b.append("<p>Keine Änderung im Nachweis.</p>\n");
            return;
        }
        for (JsonNode change : changes) {
            b.append("<h3>Aufgabe ").append(esc(str(change, "task_ref"))).append("</h3>\n<table>\n");
            row(b, "Spezifikationen", joined(change.get("spec_refs")));
            row(b, "Commits", joined(change.get("commits")));
            JsonNode merge = change.get("merge");
            row(b, "Merge-Commit", str(merge, "commit"));
            JsonNode approval = merge == null ? null : merge.get("human_approval");
            row(b, "Menschliche Freigabe", approval == null || approval.isNull()
                    ? "fehlt" : str(approval, "by") + " am " + str(approval, "at"));
            JsonNode report = change.get("review_report");
            if (report == null || report.isNull()) {
                row(b, "Prüfstand-Bericht", "fehlt");
            } else {
                JsonNode f = report.get("findings");
                row(b, "Prüfstand-Bericht", "Hash " + str(report, "hash")
                        + "; Befunde kritisch " + str(f, "critical") + ", hoch " + str(f, "high")
                        + ", mittel " + str(f, "medium") + ", niedrig " + str(f, "low"));
                List<String> coverage = items(report, "criterion_coverage").stream()
                        .map(c -> str(c, "criterion_id") + ": " + str(c, "status")).toList();
                row(b, "Spec-Abdeckung", coverage.isEmpty() ? EMPTY : String.join("; ", coverage));
            }
            List<String> feedback = items(change, "review_feedback").stream()
                    .map(f -> str(f, "id") + " " + str(f, "decision") + " durch " + str(f, "by")).toList();
            row(b, "Review-Feedback", feedback.isEmpty() ? EMPTY : String.join("; ", feedback));
            b.append("</table>\n");
        }
    }

    private static void appendAiUsage(StringBuilder b, JsonNode doc) {
        b.append("<h2>KI-Beteiligung</h2>\n");
        List<JsonNode> usage = items(doc, "ai_usage");
        if (usage.isEmpty()) {
            b.append("<p>Keine KI-Läufe im Nachweis.</p>\n");
            return;
        }
        table(b, List.of("Zeitpunkt", "Spec", "Aufgabe", "Dienst", "Modell", "Version", "Datenklasse", "Kosten (EUR)"),
                usage.stream().map(u -> List.of(str(u, "occurred_at"), str(u, "spec_ref"), str(u, "task_ref"),
                        str(u, "service"), str(u, "model"), str(u, "model_version"), str(u, "data_class"),
                        str(u, "cost_eur"))).toList());

        Map<String, Double> perSpec = new LinkedHashMap<>();
        for (JsonNode u : usage) {
            perSpec.merge(str(u, "spec_ref"), u.get("cost_eur") == null ? 0.0 : u.get("cost_eur").asDouble(), Double::sum);
        }
        List<List<String>> sums = new ArrayList<>();
        perSpec.forEach((spec, sum) -> sums.add(List.of(spec, String.format(Locale.ROOT, "%.4f", sum))));
        table(b, List.of("Spec", "Kosten je Spec (EUR)"), sums);
    }

    private static void appendKnowledge(StringBuilder b, JsonNode doc) {
        b.append("<h2>Wissen</h2>\n");
        List<List<String>> pages = items(doc, "knowledge").stream()
                .map(k -> List.of(str(k, "page"), str(k, "revision"))).toList();
        if (pages.isEmpty()) {
            b.append("<p>Keine aktualisierten Wiki-Seiten.</p>\n");
            return;
        }
        table(b, List.of("Seite", "Revision"), pages);
    }

    // ---- Bausteine ----------------------------------------------------------

    private static void row(StringBuilder b, String label, String value) {
        b.append("<tr><th>").append(esc(label)).append("</th><td>").append(esc(value)).append("</td></tr>\n");
    }

    private static void table(StringBuilder b, List<String> headers, List<List<String>> rows) {
        b.append("<table>\n<tr>");
        for (String h : headers) {
            b.append("<th>").append(esc(h)).append("</th>");
        }
        b.append("</tr>\n");
        for (List<String> cells : rows) {
            b.append("<tr>");
            for (String cell : cells) {
                b.append("<td>").append(esc(cell)).append("</td>");
            }
            b.append("</tr>\n");
        }
        b.append("</table>\n");
    }

    private static String statusLabel(String status) {
        return switch (status) {
            case "complete" -> "vollständig";
            case "with_gaps" -> "mit Lücken";
            default -> status;
        };
    }

    /** Ersetzt nur die Markup-Zeichen. Umlaute und andere Zeichen bleiben als UTF-8-Zeichen stehen. */
    private static String esc(String value) {
        String v = value == null ? EMPTY : value;
        StringBuilder out = new StringBuilder(v.length() + 16);
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    private static String str(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.isNull()) {
            return EMPTY;
        }
        return value.isString() ? value.stringValue() : value.toString();
    }

    private static String joined(JsonNode array) {
        List<String> values = new ArrayList<>();
        if (array != null && array.isArray()) {
            for (int i = 0; i < array.size(); i++) {
                JsonNode item = array.get(i);
                values.add(item.isString() ? item.stringValue() : item.toString());
            }
        }
        return values.isEmpty() ? EMPTY : String.join(", ", values);
    }

    private static List<JsonNode> items(JsonNode parent, String field) {
        JsonNode array = parent == null ? null : parent.get(field);
        List<JsonNode> items = new ArrayList<>();
        if (array != null && array.isArray()) {
            for (int i = 0; i < array.size(); i++) {
                items.add(array.get(i));
            }
        }
        return items;
    }
}
