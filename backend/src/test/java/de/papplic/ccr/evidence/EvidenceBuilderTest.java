package de.papplic.ccr.evidence;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests des Nachweis-Builders (WS-06 T6, Spec A-3, A-5, AK-1, AK-2, AK-4).
 * Der Builder ist eine reine Funktion ueber Ereignis-Records, ohne Spring und ohne Datenbank.
 */
class EvidenceBuilderTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Path FIXTURES = resolveFixturesDir();

    private static Path resolveFixturesDir() {
        String env = System.getenv("SDLC_CONTRACTS_DIR");
        if (env != null && !env.isBlank()) {
            Path fromEnv = Path.of(env, "fixtures", "evidence", "valid");
            if (Files.exists(fromEnv)) {
                return fromEnv;
            }
        }
        Path ciCheckout = Path.of("..", ".contracts", "fixtures", "evidence", "valid");
        if (Files.exists(ciCheckout)) {
            return ciCheckout;
        }
        return Path.of("..", "..", "sdlc-contracts", "fixtures", "evidence", "valid");
    }
    private static final String TRACE = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static final String SPEC_CHECKSUM =
            "sha256:51a3b55918233b178c06474b5d42dd603131decb3c243716d34a3ea79f317085";
    private static final EvidenceEvent.SpecRef SPEC =
            new EvidenceEvent.SpecRef("SPEC-GP-PASSWD", 1, SPEC_CHECKSUM);
    private static final EvidenceBuilder.ReleaseInfo RELEASE = new EvidenceBuilder.ReleaseInfo(
            "REL-DEMO-2026-11-13", Instant.parse("2026-11-13T19:00:00Z"), "evidence-builder",
            "simulated", "aaaaaaa", "bbbbbbb");
    private static final String LLM_RUN_ID = "3f2504e0-4f89-41d3-9a0c-0305e82c3301";

    private static final Map<String, List<String>> FULL_EVIDENCE = Map.of(
            "AK-1", List.of("ticket:TP-1", "test:reset_link_sent"),
            "AK-2", List.of("ticket:TP-2", "test:token_single_use"),
            "AK-3", List.of("test:reset_expired_link_rejected"));

    // ---- AK-1 ----------------------------------------------------------------

    @Test
    void ak1_vollstaendiger_lauf_ergibt_status_complete_ohne_luecken() {
        EvidenceDocument doc = EvidenceBuilder.build(RELEASE, completeEvents(), null);

        assertThat(doc.status()).isEqualTo("complete");
        assertThat(doc.gaps()).isEmpty();
        assertThat(doc.specs()).hasSize(1);
        assertThat(doc.specs().getFirst().approvals())
                .containsExactly(new EvidenceDocument.Approval(1, "freigabe-demo", Instant.parse("2026-11-13T18:00:00Z")));
        assertThat(doc.specs().getFirst().criteria()).hasSize(3);
        assertThat(doc.changes()).hasSize(1);
        assertThat(doc.changes().getFirst().reviewReport()).isNotNull();
        assertThat(doc.changes().getFirst().reviewFeedback()).hasSize(1);
        assertThat(doc.aiUsage()).hasSize(1);
        assertThat(doc.knowledge()).hasSize(1);
    }

    @Test
    void ak1_ergebnis_entspricht_fixture_complete_json_und_hash_stimmt() throws IOException {
        Path fixture = FIXTURES.resolve("complete.json");
        assertThat(Files.exists(fixture))
                .as("Fixture fehlt: %s (erwartet wird das Schwesterverzeichnis sdlc-contracts)", fixture.toAbsolutePath())
                .isTrue();
        JsonNode expected = JSON.readTree(Files.readString(fixture, StandardCharsets.UTF_8));

        EvidenceDocument doc = EvidenceBuilder.build(RELEASE, completeEvents(), null);

        assertThat(doc.integrity().hash()).isEqualTo(expected.path("integrity").path("hash").stringValue());
        assertThat(JSON.readTree(doc.canonicalJson())).isEqualTo(expected);
    }

    // ---- AK-2 ----------------------------------------------------------------

    @Test
    void ak2_merge_ohne_pruefbericht_ergibt_with_gaps_und_genau_diese_luecke() {
        List<EvidenceEvent> events = List.of(
                specApproved(1),
                taskDone(10, "TASK-1", "bbbbbbb", "2026-11-13T18:40:00Z"),
                review(11, "TASK-1", "bbbbbbb", "2026-11-13T18:42:00Z", FULL_EVIDENCE),
                mergeApproved(12, "TASK-1", "bbbbbbb", "2026-11-13T18:45:00Z"),
                taskDone(13, "TASK-2", "ccccccc", "2026-11-13T18:55:00Z"),
                mergeApproved(14, "TASK-2", "ccccccc", "2026-11-13T19:00:00Z"));

        EvidenceDocument doc = EvidenceBuilder.build(RELEASE, events, null);

        assertThat(doc.status()).isEqualTo("with_gaps");
        assertThat(doc.gaps()).containsExactly(new EvidenceDocument.Gap(
                "MERGE_WITHOUT_REVIEW_REPORT", "TASK-2 / ccccccc", "kein Prüfstand-Bericht"));
        assertThat(doc.changes().getFirst().taskRef()).isEqualTo("TASK-1");
        assertThat(doc.changes().get(1).reviewReport()).isNull();
    }

    // ---- AK-4 ----------------------------------------------------------------

    @Test
    void ak4_dasselbe_ereignis_zweimal_erscheint_genau_einmal() {
        List<EvidenceEvent> once = completeEvents();
        List<EvidenceEvent> twice = new ArrayList<>(once);
        twice.addAll(once);

        EvidenceDocument doc = EvidenceBuilder.build(RELEASE, twice, null);

        assertThat(doc.aiUsage()).hasSize(1);
        assertThat(doc.specs().getFirst().approvals()).hasSize(1);
        assertThat(doc.knowledge()).hasSize(1);
        assertThat(doc.changes().getFirst().reviewFeedback()).hasSize(1);
        assertThat(doc.canonicalJson()).isEqualTo(EvidenceBuilder.build(RELEASE, once, null).canonicalJson());
    }

    // ---- weitere Luecken -----------------------------------------------------

    @Test
    void merge_ohne_menschliche_freigabe_ergibt_luecke() {
        List<EvidenceEvent> events = List.of(
                specApproved(1),
                taskDone(10, "TASK-1", "bbbbbbb", "2026-11-13T18:40:00Z"),
                review(11, "TASK-1", "bbbbbbb", "2026-11-13T18:42:00Z", FULL_EVIDENCE));

        EvidenceDocument doc = EvidenceBuilder.build(RELEASE, events, null);

        assertThat(doc.status()).isEqualTo("with_gaps");
        assertThat(doc.gaps()).containsExactly(new EvidenceDocument.Gap(
                "MERGE_WITHOUT_HUMAN_APPROVAL", "TASK-1 / bbbbbbb", "keine menschliche Freigabe des Merges"));
    }

    @Test
    void spec_ohne_spec_approved_ergibt_luecke() {
        List<EvidenceEvent> events = List.of(
                taskDone(10, "TASK-1", "bbbbbbb", "2026-11-13T18:40:00Z"),
                review(11, "TASK-1", "bbbbbbb", "2026-11-13T18:42:00Z", FULL_EVIDENCE),
                mergeApproved(12, "TASK-1", "bbbbbbb", "2026-11-13T18:45:00Z"));

        EvidenceDocument doc = EvidenceBuilder.build(RELEASE, events, null);

        assertThat(doc.status()).isEqualTo("with_gaps");
        assertThat(doc.gaps()).containsExactly(new EvidenceDocument.Gap(
                "SPEC_WITHOUT_APPROVAL", "SPEC-GP-PASSWD", "kein spec.approved (Gate 1)"));
    }

    @Test
    void kriterium_ohne_beleg_ergibt_luecke() {
        Map<String, List<String>> evidenceWithoutAk2 = Map.of(
                "AK-1", List.of("ticket:TP-1", "test:reset_link_sent"),
                "AK-3", List.of("test:reset_expired_link_rejected"));
        List<EvidenceEvent> events = List.of(
                specApproved(1),
                taskDone(10, "TASK-1", "bbbbbbb", "2026-11-13T18:40:00Z"),
                review(11, "TASK-1", "bbbbbbb", "2026-11-13T18:42:00Z", evidenceWithoutAk2),
                mergeApproved(12, "TASK-1", "bbbbbbb", "2026-11-13T18:45:00Z"));

        EvidenceDocument doc = EvidenceBuilder.build(RELEASE, events, null);

        assertThat(doc.status()).isEqualTo("with_gaps");
        assertThat(doc.gaps()).containsExactly(new EvidenceDocument.Gap(
                "CRITERION_WITHOUT_EVIDENCE", "SPEC-GP-PASSWD AK-2", "AK-2 ohne Testbeleg"));
    }

    @Test
    void pflicht_bedrohungsmodell_fehlt_ergibt_threat_model_missing_luecke() {
        EvidenceEvent criticalWithoutThreatModel = event(1, "spec.approved", "2026-11-13T18:00:00Z", SPEC, Map.of(
                "approved_by", "freigabe-demo",
                "threat_model_required", true,
                "threat_model_present", false,
                "criteria", List.of(
                        Map.of("id", "AK-1", "text", "Auth"),
                        Map.of("id", "AK-2", "text", "Token"),
                        Map.of("id", "AK-3", "text", "Ablauf"))));
        List<EvidenceEvent> events = List.of(
                criticalWithoutThreatModel,
                taskDone(10, "TASK-1", "bbbbbbb", "2026-11-13T18:40:00Z"),
                review(11, "TASK-1", "bbbbbbb", "2026-11-13T18:42:00Z", FULL_EVIDENCE),
                mergeApproved(12, "TASK-1", "bbbbbbb", "2026-11-13T18:45:00Z"));

        EvidenceDocument doc = EvidenceBuilder.build(RELEASE, events, null);

        assertThat(doc.status()).isEqualTo("with_gaps");
        assertThat(doc.gaps()).containsExactly(new EvidenceDocument.Gap(
                "THREAT_MODEL_MISSING", "SPEC-GP-PASSWD", "Pflicht-Bedrohungsmodell (Risiken) fehlt in der Spec"));
    }

    @Test
    void vorhandenes_bedrohungsmodell_ergibt_keine_luecke() {
        EvidenceEvent criticalWithThreatModel = event(1, "spec.approved", "2026-11-13T18:00:00Z", SPEC, Map.of(
                "approved_by", "freigabe-demo",
                "threat_model_required", true,
                "threat_model_present", true,
                "criteria", List.of(
                        Map.of("id", "AK-1", "text", "Auth"),
                        Map.of("id", "AK-2", "text", "Token"),
                        Map.of("id", "AK-3", "text", "Ablauf"))));
        List<EvidenceEvent> events = List.of(
                criticalWithThreatModel,
                taskDone(10, "TASK-1", "bbbbbbb", "2026-11-13T18:40:00Z"),
                review(11, "TASK-1", "bbbbbbb", "2026-11-13T18:42:00Z", FULL_EVIDENCE),
                mergeApproved(12, "TASK-1", "bbbbbbb", "2026-11-13T18:45:00Z"));

        EvidenceDocument doc = EvidenceBuilder.build(RELEASE, events, null);

        assertThat(doc.status()).isEqualTo("complete");
        assertThat(doc.gaps()).isEmpty();
    }

    // ---- Sender-Vertrag review.completed und wiki.updated --------------------

    @Test
    void review_ohne_task_ref_und_merge_commit_wird_nicht_zugeordnet_und_ist_luecke_kein_fehler() {
        EvidenceEvent unlinked = event(11, "review.completed", "2026-11-13T18:42:00Z", null, Map.of(
                "project", "sdlc-sample",
                "commit_sha", "0123456789abcdef0123456789abcdef01234567",
                "rule_version", "1",
                "findings_total", 0,
                "findings_by_severity", Map.of("critical", 0, "high", 0, "medium", 0, "low", 0, "info", 0),
                "report_sha256", "1b416d0938c9a0012f9d872a77c6e9ea077a5769f46208508b0650e16a18a086"));
        List<EvidenceEvent> events = List.of(
                specApproved(1),
                taskDone(10, "TASK-1", "bbbbbbb", "2026-11-13T18:40:00Z"),
                unlinked,
                mergeApproved(12, "TASK-1", "bbbbbbb", "2026-11-13T18:45:00Z"));

        EvidenceDocument doc = EvidenceBuilder.build(RELEASE, events, null);

        assertThat(doc.changes().getFirst().reviewReport()).isNull();
        assertThat(doc.status()).isEqualTo("with_gaps");
        assertThat(doc.gaps()).contains(new EvidenceDocument.Gap(
                "MERGE_WITHOUT_REVIEW_REPORT", "TASK-1 / bbbbbbb", "kein Prüfstand-Bericht"));
    }

    @Test
    void wiki_updated_mit_spec_ref_ohne_spec_approved_erzeugt_spec_luecke() {
        EvidenceEvent wiki = event(20, "wiki.updated", "2026-11-13T20:43:52Z", SPEC, Map.of(
                "page", "passwd-reset.md",
                "revision", "3f9c2a1b7d4e5f60718293a4b5c6d7e8f9012345"));

        EvidenceDocument doc = EvidenceBuilder.build(RELEASE, List.of(wiki), null);

        assertThat(doc.specs()).singleElement()
                .satisfies(spec -> assertThat(spec.approvals()).isEmpty());
        assertThat(doc.gaps()).containsExactly(new EvidenceDocument.Gap(
                "SPEC_WITHOUT_APPROVAL", "SPEC-GP-PASSWD", "kein spec.approved (Gate 1)"));
        assertThat(doc.knowledge()).hasSize(1);
    }

    @Test
    void wiki_updated_mit_spec_ref_zu_freigegebener_spec_erzeugt_keine_spec_luecke() {
        EvidenceEvent wiki = event(20, "wiki.updated", "2026-11-13T20:43:52Z", SPEC, Map.of(
                "page", "passwd-reset.md",
                "revision", "3f9c2a1b7d4e5f60718293a4b5c6d7e8f9012345"));
        List<EvidenceEvent> events = new ArrayList<>(completeEvents());
        events.add(wiki);

        EvidenceDocument doc = EvidenceBuilder.build(RELEASE, events, null);

        assertThat(doc.specs()).singleElement()
                .satisfies(spec -> assertThat(spec.approvals()).hasSize(1));
        assertThat(doc.gaps()).isEmpty();
        assertThat(doc.status()).isEqualTo("complete");
    }

    // ---- Revision und Kette --------------------------------------------------

    @Test
    void erster_nachweis_startet_bei_revision_1_ohne_vorgaenger() {
        EvidenceDocument doc = EvidenceBuilder.build(RELEASE, completeEvents(), null);

        assertThat(doc.release().revision()).isEqualTo(1);
        assertThat(doc.integrity().previousHash()).isNull();
    }

    @Test
    void neue_revision_desselben_release_verweist_auf_den_vorigen_nachweis() {
        EvidenceDocument first = EvidenceBuilder.build(RELEASE, completeEvents(), null);

        EvidenceDocument second = EvidenceBuilder.build(RELEASE, completeEvents(), first);

        assertThat(second.release().revision()).isEqualTo(2);
        assertThat(second.integrity().previousHash()).isEqualTo(first.integrity().hash());
        assertThat(second.integrity().hash()).isNotEqualTo(first.integrity().hash());
    }

    @Test
    void neues_release_startet_wieder_bei_1_und_uebernimmt_previous_hash() {
        EvidenceDocument first = EvidenceBuilder.build(RELEASE, completeEvents(), null);
        EvidenceBuilder.ReleaseInfo next = new EvidenceBuilder.ReleaseInfo(
                "REL-DEMO-2026-11-14", Instant.parse("2026-11-14T09:00:00Z"), "evidence-builder",
                "simulated", "bbbbbbb", "ccccccc");

        EvidenceDocument doc = EvidenceBuilder.build(next, completeEvents(), first);

        assertThat(doc.release().revision()).isEqualTo(1);
        assertThat(doc.integrity().previousHash()).isEqualTo(first.integrity().hash());
    }

    // ---- kanonische Form (Python-Regel) --------------------------------------

    // ---- WS-21 T7: test.completed und E2E_NOT_PASSED -------------------------

    @Test
    void ws21_t7_gruener_e2e_lauf_und_criteria_evidence_zaehlen_ohne_flaky() {
        List<EvidenceEvent> events = new ArrayList<>(completeEvents());
        // Entferne review-Kriterienbelege nicht, sondern pruefe zusaetzliche test.completed-Belege
        events.add(testCompleted(20, "TASK-1", "bbbbbbb", "contract", 10, 0, "2026-11-13T18:46:00Z", List.of(
                Map.of("criterion_id", "AK-1", "test", "contract::ak1_passed", "status", "passed"),
                Map.of("criterion_id", "AK-2", "test", "contract::ak2_flaky", "status", "flaky"),
                Map.of("criterion_id", "AK-3", "test", "contract::ak3_skipped", "status", "skipped"))));
        events.add(testCompleted(21, "TASK-1", "bbbbbbb", "e2e", 5, 0, "2026-11-13T18:48:00Z", List.of()));

        EvidenceDocument doc = EvidenceBuilder.build(RELEASE, events, null);

        assertThat(doc.status()).isEqualTo("complete");
        assertThat(doc.gaps()).isEmpty();
        assertThat(doc.specs().getFirst().criteria().get(0).evidence()).contains("contract::ak1_passed");
        assertThat(doc.specs().getFirst().criteria().get(1).evidence()).doesNotContain("contract::ak2_flaky");
        assertThat(doc.specs().getFirst().criteria().get(2).evidence()).doesNotContain("contract::ak3_skipped");
    }

    @Test
    void ws21_t7_fehlende_e2e_stufe_ergibt_luecke_e2e_not_passed() {
        List<EvidenceEvent> events = new ArrayList<>(completeEvents());
        events.add(testCompleted(22, "TASK-1", "bbbbbbb", "unit", 42, 0, "2026-11-13T18:46:00Z", List.of()));

        EvidenceDocument doc = EvidenceBuilder.build(RELEASE, events, null);

        assertThat(doc.status()).isEqualTo("with_gaps");
        assertThat(doc.gaps()).containsExactly(new EvidenceDocument.Gap(
                "E2E_NOT_PASSED", "TASK-1 / bbbbbbb", "E2E-Teststufe fehlt"));
    }

    @Test
    void ws21_t7_roter_e2e_lauf_ergibt_luecke_e2e_not_passed() {
        List<EvidenceEvent> events = new ArrayList<>(completeEvents());
        events.add(testCompleted(23, "TASK-1", "bbbbbbb", "e2e", 4, 1, "2026-11-13T18:48:00Z", List.of()));

        EvidenceDocument doc = EvidenceBuilder.build(RELEASE, events, null);

        assertThat(doc.status()).isEqualTo("with_gaps");
        assertThat(doc.gaps()).containsExactly(new EvidenceDocument.Gap(
                "E2E_NOT_PASSED", "TASK-1 / bbbbbbb", "E2E-Teststufe fehlgeschlagen"));
    }

    @Test
    void ws21_t7_spaeterer_gruener_e2e_lauf_heilt_frueheren_fehler() {
        List<EvidenceEvent> events = new ArrayList<>(completeEvents());
        events.add(testCompleted(24, "TASK-1", "bbbbbbb", "e2e", 4, 1, "2026-11-13T18:47:00Z", List.of()));
        events.add(testCompleted(25, "TASK-1", "bbbbbbb", "e2e", 5, 0, "2026-11-13T18:49:00Z", List.of()));

        EvidenceDocument doc = EvidenceBuilder.build(RELEASE, events, null);

        assertThat(doc.status()).isEqualTo("complete");
        assertThat(doc.gaps()).isEmpty();
    }

    private static EvidenceEvent testCompleted(int n, String taskRef, String commit, String stage,
                                               int passed, int failed, String at,
                                               List<Map<String, Object>> criteriaEvidence) {
        return event(n, "test.completed", at, SPEC, Map.of(
                "task_ref", taskRef,
                "repo", "example-org/demo-service",
                "commit", commit,
                "stage", stage,
                "counts", Map.of("passed", passed, "failed", failed, "skipped", 0),
                "duration_seconds", 12,
                "criteria_evidence", criteriaEvidence));
    }

    @Test
    void kanonische_form_entspricht_der_python_regel() {
        assertThat(EvidenceCanonicalJson.write(Map.of("b", 1, "a", 0.0123)))
                .isEqualTo("{\"a\":0.0123,\"b\":1}");
        assertThat(EvidenceCanonicalJson.write(1.0)).isEqualTo("1.0");
        assertThat(EvidenceCanonicalJson.write(100.0)).isEqualTo("100.0");
        assertThat(EvidenceCanonicalJson.write(1e-5)).isEqualTo("1e-05");
        assertThat(EvidenceCanonicalJson.write(1e16)).isEqualTo("1e+16");
        assertThat(EvidenceCanonicalJson.write("a\"b\\\n\u0001ü"))
                .isEqualTo("\"a\\\"b\\\\\\n\\u0001ü\"");
    }

    // ---- Testdaten -----------------------------------------------------------

    /** Die Ereignisse aus complete.json: Spec-Freigabe, Merge mit Prüfbericht und Freigabe, Feedback, llm.run, Wiki. */
    private static List<EvidenceEvent> completeEvents() {
        return List.of(
                specApproved(1),
                taskDone(10, "TASK-1", "bbbbbbb", "2026-11-13T18:40:00Z"),
                review(11, "TASK-1", "bbbbbbb", "2026-11-13T18:42:00Z", FULL_EVIDENCE),
                mergeApproved(12, "TASK-1", "bbbbbbb", "2026-11-13T18:45:00Z"),
                feedback(13, "TASK-1", "2026-11-13T18:50:00Z"),
                llmRun("2026-11-13T18:30:00Z"),
                wikiUpdated(14, "2026-11-13T18:55:00Z"));
    }

    private static EvidenceEvent specApproved(int n) {
        return event(n, "spec.approved", "2026-11-13T18:00:00Z", SPEC, Map.of(
                "approved_by", "freigabe-demo",
                "criteria", List.of(
                        Map.of("id", "AK-1", "text", "Reset-Link innerhalb von fünf Minuten nach Auslösung"),
                        Map.of("id", "AK-2", "text", "Passwort wird gesetzt und Token danach ungültig"),
                        Map.of("id", "AK-3", "text", "Abgelaufener oder verwendeter Link wird abgewiesen"))));
    }

    private static EvidenceEvent taskDone(int n, String task, String mergeCommit, String at) {
        return event(n, "task.done", at, SPEC, Map.of(
                "task_ref", task,
                "commits", List.of(mergeCommit),
                "merge_commit", mergeCommit));
    }

    private static EvidenceEvent review(int n, String task, String mergeCommit, String at,
                                        Map<String, List<String>> criterionEvidence) {
        return event(n, "review.completed", at, SPEC, Map.of(
                "task_ref", task,
                "merge_commit", mergeCommit,
                "report_sha256", "sha256:bd7bb7cc3ff67041092938407bc5bcc7b0ab438585c81c626ced29865c6055f4",
                "findings_by_severity", Map.of("critical", 0, "high", 1, "medium", 2, "low", 3, "info", 4),
                "criterion_coverage", List.of(
                        Map.of("criterion_id", "AK-1", "status", "covered"),
                        Map.of("criterion_id", "AK-2", "status", "covered"),
                        Map.of("criterion_id", "AK-3", "status", "covered")),
                "criterion_evidence", criterionEvidence));
    }

    private static EvidenceEvent mergeApproved(int n, String task, String mergeCommit, String at) {
        return event(n, "merge.approved", at, null, Map.of(
                "task_ref", task,
                "merge_commit", mergeCommit,
                "approved_by", "freigabe-demo"));
    }

    private static EvidenceEvent feedback(int n, String task, String at) {
        return event(n, "review.feedback", at, null, Map.of(
                "task_ref", task,
                "id", "fb-1",
                "decision", "accepted",
                "by", "reviewer-demo"));
    }

    private static EvidenceEvent llmRun(String at) {
        return new EvidenceEvent(UUID.fromString(LLM_RUN_ID), "llm.run", Instant.parse(at), TRACE, SPEC, Map.of(
                "task_ref", "TASK-1",
                "service", "gateway",
                "model", "demo-model",
                "model_version", "2026-11",
                "data_class", "intern",
                "cost_eur", 0.0123));
    }

    private static EvidenceEvent wikiUpdated(int n, String at) {
        return event(n, "wiki.updated", at, null, Map.of(
                "page", "wiki/SPEC-GP-PASSWD",
                "revision", "r3"));
    }

    private static EvidenceEvent event(int n, String type, String at, EvidenceEvent.SpecRef spec,
                                       Map<String, Object> payload) {
        UUID id = UUID.fromString(String.format("00000000-0000-4000-8000-%012d", n));
        return new EvidenceEvent(id, type, Instant.parse(at), TRACE, spec, payload);
    }
}
