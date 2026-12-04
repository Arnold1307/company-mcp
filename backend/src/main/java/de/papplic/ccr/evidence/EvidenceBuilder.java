package de.papplic.ccr.evidence;

import de.papplic.ccr.evidence.EvidenceDocument.AiUsage;
import de.papplic.ccr.evidence.EvidenceDocument.Approval;
import de.papplic.ccr.evidence.EvidenceDocument.Change;
import de.papplic.ccr.evidence.EvidenceDocument.Criterion;
import de.papplic.ccr.evidence.EvidenceDocument.CriterionCoverage;
import de.papplic.ccr.evidence.EvidenceDocument.Feedback;
import de.papplic.ccr.evidence.EvidenceDocument.Findings;
import de.papplic.ccr.evidence.EvidenceDocument.Gap;
import de.papplic.ccr.evidence.EvidenceDocument.HumanApproval;
import de.papplic.ccr.evidence.EvidenceDocument.Integrity;
import de.papplic.ccr.evidence.EvidenceDocument.Knowledge;
import de.papplic.ccr.evidence.EvidenceDocument.Release;
import de.papplic.ccr.evidence.EvidenceDocument.ReviewReport;
import de.papplic.ccr.evidence.EvidenceDocument.Spec;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Baut den Nachweis pro Release aus gespeicherten Ereignissen (WS-06 T6, Spec A-3, AK-1, AK-2, AK-4).
 *
 * <p>Reine Funktion: keine Datenbank, kein Spring. Die Eingabe ist die Ereignisliste des Release
 * (Aufrufer filtert). Doppelte event_id zaehlen einmal (das erste Vorkommen gewinnt).
 *
 * <p>Gelesene Ereignisse und Payload-Schluessel (Vertrag dieser Version):
 * <ul>
 *   <li>{@code spec.approved} (spec_ref): {@code approved_by}, {@code criteria} = Liste aus {@code id}, {@code text}.
 *       Zeitpunkt der Freigabe ist {@code occurred_at}.</li>
 *   <li>{@code task.done} (task_ref, spec_ref): {@code commits}, {@code merge_commit}. Ein Merge liegt vor,
 *       wenn {@code merge_commit} gesetzt ist.</li>
 *   <li>{@code review.completed} (spec_ref): {@code task_ref}, {@code merge_commit} (optional: fehlen sie,
 *       ist die Pruefung keinem Merge zugeordnet), {@code report_sha256}, {@code findings_by_severity}
 *       (critical, high, medium, low; {@code info} wird ignoriert), {@code criterion_coverage} (criterion_id, status),
 *       {@code criterion_evidence} (Map: Kriterium -&gt; Liste der Belege). Namen nach
 *       sdlc-contracts {@code review-completed.payload.schema.json}.</li>
 *   <li>{@code merge.approved}: {@code task_ref}, {@code merge_commit}, {@code approved_by}.</li>
 *   <li>{@code review.feedback}: {@code task_ref}, {@code id}, {@code decision}, {@code by}.</li>
 *   <li>{@code llm.run} (spec_ref, Pflicht): {@code task_ref}, {@code service}, {@code model},
 *       {@code model_version}, {@code data_class}, {@code cost_eur}.</li>
 *   <li>{@code wiki.updated}: {@code page}, {@code revision}. Pro Seite zaehlt die letzte Revision.</li>
 * </ul>
 *
 * <p>Lücken ({@code gaps}) werden aus dem Modell abgeleitet: Merge ohne Pruefbericht, Merge ohne
 * menschliche Freigabe, Spec ohne spec.approved, Kriterium ohne Beleg. Status ist {@code complete}
 * genau dann, wenn es keine Lücken gibt.
 */
public final class EvidenceBuilder {

    private static final String TASK_DONE = "task.done";
    private static final String MERGE_APPROVED = "merge.approved";
    private static final String REVIEW_COMPLETED = "review.completed";
    private static final String REVIEW_FEEDBACK = "review.feedback";
    private static final String LLM_RUN = "llm.run";
    private static final String SPEC_APPROVED = "spec.approved";
    private static final String WIKI_UPDATED = "wiki.updated";
    private static final String TEST_COMPLETED = "test.completed";

    private static final Set<String> ENVIRONMENTS = Set.of("simulated", "staging", "production");
    private static final Comparator<SpecKey> SPEC_ORDER = Comparator.comparing(SpecKey::ref)
            .thenComparingInt(SpecKey::version)
            .thenComparing(SpecKey::checksum);

    private static final String REASON_NO_REVIEW_REPORT = "kein Prüfstand-Bericht";
    private static final String REASON_NO_HUMAN_APPROVAL = "keine menschliche Freigabe des Merges";
    private static final String REASON_NO_SPEC_APPROVAL = "kein spec.approved (Gate 1)";
    private static final String REASON_E2E_MISSING = "E2E-Teststufe fehlt";
    private static final String REASON_E2E_FAILED = "E2E-Teststufe fehlgeschlagen";
    private static final String REASON_THREAT_MODEL_MISSING = "Pflicht-Bedrohungsmodell (Risiken) fehlt in der Spec";

    private EvidenceBuilder() {}

    /** Angaben zum Release, das der Nachweis beschreibt. */
    public record ReleaseInfo(String id, Instant builtAt, String builtBy, String environment,
                              String commitFrom, String commitTo) {
        public ReleaseInfo {
            requireNonBlank(id, "release.id");
            Objects.requireNonNull(builtAt, "release.builtAt");
            requireNonBlank(builtBy, "release.builtBy");
            if (!ENVIRONMENTS.contains(environment)) {
                throw new IllegalArgumentException("release.environment unbekannt: " + environment);
            }
            requireNonBlank(commitFrom, "release.commitFrom");
            requireNonBlank(commitTo, "release.commitTo");
        }
    }

    /**
     * Baut den Nachweis. {@code previous} ist der vorige Nachweis (null beim ersten).
     * Gleiche release.id wie {@code previous}: neue Revision (vorige + 1). Sonst Revision 1.
     * {@code integrity.previous_hash} ist immer der Hash von {@code previous}.
     */
    public static EvidenceDocument build(ReleaseInfo release, List<EvidenceEvent> events, EvidenceDocument previous) {
        Objects.requireNonNull(release, "release");
        List<EvidenceEvent> ordered = dedupeAndSort(Objects.requireNonNull(events, "events"));

        List<Change> changes = changes(ordered);
        List<Spec> specs = specs(ordered);
        List<Gap> gaps = gaps(release, ordered, changes, specs);

        int revision = previous != null && previous.release().id().equals(release.id())
                ? previous.release().revision() + 1
                : 1;
        String previousHash = previous == null ? null : previous.integrity().hash();

        EvidenceDocument unsigned = new EvidenceDocument(
                gaps.isEmpty() ? "complete" : "with_gaps",
                new Release(release.id(), release.builtAt(), release.builtBy(), release.environment(),
                        release.commitFrom(), release.commitTo(), revision),
                specs,
                changes,
                aiUsage(ordered),
                knowledge(ordered),
                gaps,
                new Integrity(EvidenceDocument.HASH_ALGORITHM, null, previousHash));
        return unsigned.withHash(EvidenceCanonicalJson.sha256Prefixed(unsigned.canonicalJson()));
    }

    // ---- Eingabe ------------------------------------------------------------

    /** Idempotenz (AK-4): gleiche event_id nur einmal, das erste Vorkommen gewinnt. Danach stabile Reihenfolge. */
    private static List<EvidenceEvent> dedupeAndSort(List<EvidenceEvent> events) {
        Map<UUID, EvidenceEvent> byId = new LinkedHashMap<>();
        for (EvidenceEvent event : events) {
            byId.putIfAbsent(event.eventId(), event);
        }
        List<EvidenceEvent> ordered = new ArrayList<>(byId.values());
        ordered.sort(Comparator.comparing(EvidenceEvent::occurredAt).thenComparing(EvidenceEvent::eventId));
        return ordered;
    }

    // ---- Changes (Merges) ---------------------------------------------------

    private static List<Change> changes(List<EvidenceEvent> events) {
        Map<String, EvidenceEvent> merges = new TreeMap<>();
        for (EvidenceEvent event : events) {
            if (TASK_DONE.equals(event.eventType()) && event.payload().get("merge_commit") != null) {
                merges.putIfAbsent(requireText(event, "task_ref"), event);
            }
        }
        List<Change> changes = new ArrayList<>();
        for (Map.Entry<String, EvidenceEvent> entry : merges.entrySet()) {
            String task = entry.getKey();
            EvidenceEvent done = entry.getValue();
            String mergeCommit = requireText(done, "merge_commit");
            changes.add(new Change(
                    task,
                    specRefsOf(events, task),
                    stringList(done, "commits"),
                    mergeCommit,
                    humanApproval(events, task, mergeCommit),
                    reviewReport(events, task, mergeCommit),
                    feedback(events, task)));
        }
        return changes;
    }

    private static List<String> specRefsOf(List<EvidenceEvent> events, String task) {
        TreeSet<String> refs = new TreeSet<>();
        for (EvidenceEvent event : events) {
            if (event.specRef() != null && task.equals(optionalText(event, "task_ref"))) {
                refs.add(event.specRef().ref());
            }
        }
        return new ArrayList<>(refs);
    }

    private static HumanApproval humanApproval(List<EvidenceEvent> events, String task, String mergeCommit) {
        for (EvidenceEvent event : events) {
            if (MERGE_APPROVED.equals(event.eventType()) && matchesMerge(event, task, mergeCommit)) {
                return new HumanApproval(requireText(event, "approved_by"), event.occurredAt());
            }
        }
        return null;
    }

    /** Die letzte Prüfung zu diesem Merge zaehlt. */
    private static ReviewReport reviewReport(List<EvidenceEvent> events, String task, String mergeCommit) {
        EvidenceEvent latest = null;
        for (EvidenceEvent event : events) {
            if (REVIEW_COMPLETED.equals(event.eventType()) && matchesMerge(event, task, mergeCommit)) {
                latest = event;
            }
        }
        if (latest == null) {
            return null;
        }
        Map<?, ?> findings = requireMap(latest, "findings_by_severity");
        List<CriterionCoverage> coverage = new ArrayList<>();
        for (Map<?, ?> item : mapList(latest, "criterion_coverage")) {
            coverage.add(new CriterionCoverage(mapText(item, "criterion_id", latest), mapText(item, "status", latest)));
        }
        return new ReviewReport(
                requireText(latest, "report_sha256"),
                new Findings(
                        intValue(findings, "critical", latest),
                        intValue(findings, "high", latest),
                        intValue(findings, "medium", latest),
                        intValue(findings, "low", latest)),
                coverage);
    }

    private static List<Feedback> feedback(List<EvidenceEvent> events, String task) {
        List<Feedback> feedback = new ArrayList<>();
        for (EvidenceEvent event : events) {
            if (REVIEW_FEEDBACK.equals(event.eventType()) && task.equals(optionalText(event, "task_ref"))) {
                feedback.add(new Feedback(requireText(event, "id"), requireText(event, "decision"),
                        requireText(event, "by")));
            }
        }
        return feedback;
    }

    private static boolean matchesMerge(EvidenceEvent event, String task, String mergeCommit) {
        return task.equals(optionalText(event, "task_ref")) && mergeCommit.equals(optionalText(event, "merge_commit"));
    }

    // ---- Specs --------------------------------------------------------------

    private static List<Spec> specs(List<EvidenceEvent> events) {
        Map<SpecKey, List<EvidenceEvent>> bySpec = new TreeMap<>(SPEC_ORDER);
        for (EvidenceEvent event : events) {
            if (event.specRef() != null) {
                bySpec.computeIfAbsent(SpecKey.of(event.specRef()), key -> new ArrayList<>()).add(event);
            } else if (SPEC_APPROVED.equals(event.eventType())) {
                throw new IllegalArgumentException("spec.approved ohne spec_ref: " + event.eventId());
            }
        }

        List<Spec> specs = new ArrayList<>();
        for (Map.Entry<SpecKey, List<EvidenceEvent>> entry : bySpec.entrySet()) {
            SpecKey key = entry.getKey();
            List<Approval> approvals = new ArrayList<>();
            List<Map<?, ?>> definitions = null;
            Map<String, Set<String>> evidence = new LinkedHashMap<>();
            for (EvidenceEvent event : entry.getValue()) {
                if (SPEC_APPROVED.equals(event.eventType())) {
                    approvals.add(new Approval(1, requireText(event, "approved_by"), event.occurredAt()));
                    if (definitions == null) {
                        definitions = mapList(event, "criteria");
                    }
                } else if (REVIEW_COMPLETED.equals(event.eventType())) {
                    collectEvidence(event, evidence);
                } else if (TEST_COMPLETED.equals(event.eventType())) {
                    collectTestCriteriaEvidence(event, evidence);
                }
            }
            List<Criterion> criteria = new ArrayList<>();
            if (definitions != null) {
                for (Map<?, ?> definition : definitions) {
                    String id = mapText(definition, "id", null);
                    criteria.add(new Criterion(id, mapText(definition, "text", null),
                            new ArrayList<>(evidence.getOrDefault(id, Set.of()))));
                }
            }
            specs.add(new Spec(key.ref(), key.version(), key.checksum(), approvals, criteria));
        }
        return specs;
    }

    private static void collectEvidence(EvidenceEvent event, Map<String, Set<String>> evidence) {
        Object raw = event.payload().get("criterion_evidence");
        if (raw == null) {
            return;
        }
        if (!(raw instanceof Map<?, ?> byCriterion)) {
            throw invalid(event, "criterion_evidence ist keine Map");
        }
        for (Map.Entry<?, ?> entry : byCriterion.entrySet()) {
            Set<String> items = evidence.computeIfAbsent(String.valueOf(entry.getKey()), k -> new LinkedHashSet<>());
            if (entry.getValue() instanceof List<?> list) {
                for (Object item : list) {
                    items.add(String.valueOf(item));
                }
            }
        }
    }

    /**
     * Übernimmt bestandene Kriterien-Belege aus {@code test.completed} (WS-21 A-5, A-7).
     * Flaky-, übersprungene und fehlgeschlagene Tests zählen ausdrücklich nicht als Beleg.
     */
    private static void collectTestCriteriaEvidence(EvidenceEvent event, Map<String, Set<String>> evidence) {
        for (Map<?, ?> item : mapList(event, "criteria_evidence")) {
            if ("passed".equals(item.get("status"))) {
                String criterionId = mapText(item, "criterion_id", event);
                String test = mapText(item, "test", event);
                evidence.computeIfAbsent(criterionId, k -> new LinkedHashSet<>()).add(test);
            }
        }
    }

    // ---- KI-Nutzung und Wissen ----------------------------------------------

    private static List<AiUsage> aiUsage(List<EvidenceEvent> events) {
        List<AiUsage> usage = new ArrayList<>();
        for (EvidenceEvent event : events) {
            if (!LLM_RUN.equals(event.eventType())) {
                continue;
            }
            if (event.specRef() == null) {
                throw new IllegalArgumentException("llm.run ohne spec_ref: " + event.eventId());
            }
            usage.add(new AiUsage(
                    event.eventId(),
                    event.specRef().ref(),
                    optionalText(event, "task_ref"),
                    requireText(event, "service"),
                    requireText(event, "model"),
                    requireText(event, "model_version"),
                    requireText(event, "data_class"),
                    requireNumber(event, "cost_eur"),
                    event.occurredAt()));
        }
        return usage;
    }

    private static List<Knowledge> knowledge(List<EvidenceEvent> events) {
        Map<String, Knowledge> latestPerPage = new TreeMap<>();
        for (EvidenceEvent event : events) {
            if (WIKI_UPDATED.equals(event.eventType())) {
                String page = requireText(event, "page");
                latestPerPage.put(page, new Knowledge(page, requireText(event, "revision")));
            }
        }
        return new ArrayList<>(latestPerPage.values());
    }

    // ---- Lücken -------------------------------------------------------------

    private static List<Gap> gaps(ReleaseInfo release, List<EvidenceEvent> events, List<Change> changes, List<Spec> specs) {
        List<Gap> gaps = new ArrayList<>();
        List<EvidenceEvent> testRuns = events.stream()
                .filter(e -> TEST_COMPLETED.equals(e.eventType()))
                .toList();
        for (Change change : changes) {
            String subject = change.taskRef() + " / " + change.mergeCommit();
            if (change.reviewReport() == null) {
                gaps.add(new Gap("MERGE_WITHOUT_REVIEW_REPORT", subject, REASON_NO_REVIEW_REPORT));
            }
            if (change.humanApproval() == null) {
                gaps.add(new Gap("MERGE_WITHOUT_HUMAN_APPROVAL", subject, REASON_NO_HUMAN_APPROVAL));
            }
            if (!testRuns.isEmpty()) {
                checkE2eGap(subject, matchingTestRuns(testRuns, change, release.commitTo()), gaps);
            }
        }
        if (changes.isEmpty() && !testRuns.isEmpty()) {
            checkE2eGap(release.id(), testRuns, gaps);
        }
        for (Spec spec : specs) {
            if (spec.approvals().isEmpty()) {
                gaps.add(new Gap("SPEC_WITHOUT_APPROVAL", spec.ref(), REASON_NO_SPEC_APPROVAL));
            }
            if (hasMissingThreatModel(events, spec.ref())) {
                gaps.add(new Gap("THREAT_MODEL_MISSING", spec.ref(), REASON_THREAT_MODEL_MISSING));
            }
            for (Criterion criterion : spec.criteria()) {
                if (criterion.evidence().isEmpty()) {
                    gaps.add(new Gap("CRITERION_WITHOUT_EVIDENCE", spec.ref() + " " + criterion.id(),
                            criterion.id() + " ohne Testbeleg"));
                }
            }
        }
        return gaps;
    }

    private static boolean hasMissingThreatModel(List<EvidenceEvent> events, String specRef) {
        for (EvidenceEvent event : events) {
            if (SPEC_APPROVED.equals(event.eventType())
                    && event.specRef() != null
                    && specRef.equals(event.specRef().ref())
                    && Boolean.TRUE.equals(event.payload().get("threat_model_required"))
                    && !Boolean.TRUE.equals(event.payload().get("threat_model_present"))) {
                return true;
            }
        }
        return false;
    }

    private static List<EvidenceEvent> matchingTestRuns(List<EvidenceEvent> testRuns, Change change, String releaseCommitTo) {
        List<EvidenceEvent> matched = new ArrayList<>();
        for (EvidenceEvent run : testRuns) {
            String taskRef = optionalText(run, "task_ref");
            String commit = optionalText(run, "commit");
            if (change.taskRef().equals(taskRef)
                    || (commit != null && (commit.equals(change.mergeCommit())
                            || change.commits().contains(commit)
                            || commit.equals(releaseCommitTo)))) {
                matched.add(run);
            }
        }
        return matched;
    }

    /** WS-21 A-6: Pro Änderung zählt der letzte {@code test.completed} der Stufe {@code e2e}. */
    private static void checkE2eGap(String subject, List<EvidenceEvent> runs, List<Gap> gaps) {
        EvidenceEvent latestE2e = null;
        for (EvidenceEvent run : runs) {
            if ("e2e".equals(optionalText(run, "stage"))) {
                latestE2e = run;
            }
        }
        if (latestE2e == null) {
            gaps.add(new Gap("E2E_NOT_PASSED", subject, REASON_E2E_MISSING));
            return;
        }
        Map<?, ?> counts = requireMap(latestE2e, "counts");
        if (intValue(counts, "failed", latestE2e) > 0) {
            gaps.add(new Gap("E2E_NOT_PASSED", subject, REASON_E2E_FAILED));
        }
    }

    // ---- Payload-Zugriff ----------------------------------------------------

    private static String requireText(EvidenceEvent event, String key) {
        String value = optionalText(event, key);
        if (value == null || value.isEmpty()) {
            throw invalid(event, "payload." + key + " fehlt oder ist kein Text");
        }
        return value;
    }

    private static String optionalText(EvidenceEvent event, String key) {
        return event.payload().get(key) instanceof String s ? s : null;
    }

    private static double requireNumber(EvidenceEvent event, String key) {
        if (event.payload().get(key) instanceof Number n) {
            return n.doubleValue();
        }
        throw invalid(event, "payload." + key + " fehlt oder ist keine Zahl");
    }

    private static List<String> stringList(EvidenceEvent event, String key) {
        List<String> values = new ArrayList<>();
        if (event.payload().get(key) instanceof List<?> items) {
            for (Object item : items) {
                values.add(String.valueOf(item));
            }
        }
        return values;
    }

    private static List<Map<?, ?>> mapList(EvidenceEvent event, String key) {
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

    private static Map<?, ?> requireMap(EvidenceEvent event, String key) {
        if (event.payload().get(key) instanceof Map<?, ?> map) {
            return map;
        }
        throw invalid(event, "payload." + key + " fehlt oder ist kein Objekt");
    }

    private static int intValue(Map<?, ?> map, String key, EvidenceEvent event) {
        if (map.get(key) instanceof Number n) {
            return n.intValue();
        }
        throw invalid(event, "findings." + key + " fehlt oder ist keine Zahl");
    }

    private static String mapText(Map<?, ?> map, String key, EvidenceEvent event) {
        if (map.get(key) instanceof String s && !s.isEmpty()) {
            return s;
        }
        throw new IllegalArgumentException((event == null ? "" : event.eventId() + ": ") + key + " fehlt oder ist kein Text");
    }

    private static IllegalArgumentException invalid(EvidenceEvent event, String message) {
        return new IllegalArgumentException(event.eventType() + " " + event.eventId() + ": " + message);
    }

    private static void requireNonBlank(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " fehlt");
        }
    }

    /** Schluessel einer Spec-Version: Ref, Version und Checksum zusammen. */
    private record SpecKey(String ref, int version, String checksum) {
        static SpecKey of(EvidenceEvent.SpecRef specRef) {
            return new SpecKey(specRef.ref(), specRef.version(), specRef.checksum());
        }
    }
}
