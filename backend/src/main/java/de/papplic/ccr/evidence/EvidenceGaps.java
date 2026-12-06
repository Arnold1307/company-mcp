package de.papplic.ccr.evidence;

import de.papplic.ccr.evidence.EvidenceBuilder.ReleaseInfo;
import de.papplic.ccr.evidence.EvidenceDocument.Change;
import de.papplic.ccr.evidence.EvidenceDocument.Criterion;
import de.papplic.ccr.evidence.EvidenceDocument.Gap;
import de.papplic.ccr.evidence.EvidenceDocument.Spec;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static de.papplic.ccr.evidence.EvidencePayload.intValue;
import static de.papplic.ccr.evidence.EvidencePayload.optionalText;
import static de.papplic.ccr.evidence.EvidencePayload.requireMap;

/**
 * Luecken im Release-Nachweis: Merge ohne Pruefbericht oder menschliche Freigabe, fehlende oder
 * fehlgeschlagene E2E-Stufe, Spec ohne Freigabe oder Pflicht-Bedrohungsmodell, Kriterium ohne Testbeleg.
 */
final class EvidenceGaps {

    private static final String REASON_NO_REVIEW_REPORT = "kein Prüfstand-Bericht";
    private static final String REASON_NO_HUMAN_APPROVAL = "keine menschliche Freigabe des Merges";
    private static final String REASON_NO_SPEC_APPROVAL = "kein spec.approved (Gate 1)";
    private static final String REASON_E2E_MISSING = "E2E-Teststufe fehlt";
    private static final String REASON_E2E_FAILED = "E2E-Teststufe fehlgeschlagen";
    private static final String REASON_THREAT_MODEL_MISSING = "Pflicht-Bedrohungsmodell (Risiken) fehlt in der Spec";

    private EvidenceGaps() {}

    static List<Gap> find(ReleaseInfo release, List<EvidenceEvent> events, List<Change> changes, List<Spec> specs) {
        List<Gap> gaps = new ArrayList<>();
        List<EvidenceEvent> testRuns = events.stream()
                .filter(e -> EvidenceBuilder.TEST_COMPLETED.equals(e.eventType()))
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
            if (EvidenceBuilder.SPEC_APPROVED.equals(event.eventType())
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
}
