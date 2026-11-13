package de.papplic.ccr.evidence;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Typisierte Form eines Nachweises nach sdlc-evidence/v1 (WS-06 T6, Schema in sdlc-contracts).
 *
 * <p>{@link #canonicalJson()} liefert die kanonische Form. Ist {@code integrity.hash} gesetzt, ist es
 * das vollstaendige Dokument; ist er null, ist es der Hash-Input (Feld fehlt, wie bei Python {@code pop("hash")}).
 */
public record EvidenceDocument(String status, Release release, List<Spec> specs, List<Change> changes,
                               List<AiUsage> aiUsage, List<Knowledge> knowledge, List<Gap> gaps,
                               Integrity integrity) {

    public static final String SCHEMA_VERSION = "sdlc-evidence/v1";
    public static final String HASH_ALGORITHM = "sha256";

    public record Release(String id, Instant builtAt, String builtBy, String environment,
                          String commitFrom, String commitTo, int revision) {}

    public record Spec(String ref, int version, String checksum, List<Approval> approvals, List<Criterion> criteria) {}

    public record Approval(int gate, String by, Instant at) {}

    public record Criterion(String id, String text, List<String> evidence) {}

    public record Change(String taskRef, List<String> specRefs, List<String> commits, String mergeCommit,
                         HumanApproval humanApproval, ReviewReport reviewReport, List<Feedback> reviewFeedback) {}

    public record HumanApproval(String by, Instant at) {}

    public record ReviewReport(String hash, Findings findings, List<CriterionCoverage> criterionCoverage) {}

    public record Findings(int critical, int high, int medium, int low) {}

    public record CriterionCoverage(String criterionId, String status) {}

    public record Feedback(String id, String decision, String by) {}

    public record AiUsage(UUID eventId, String specRef, String taskRef, String service, String model,
                          String modelVersion, String dataClass, double costEur, Instant occurredAt) {}

    public record Knowledge(String page, String revision) {}

    public record Gap(String code, String subject, String reason) {}

    public record Integrity(String hashAlgorithm, String hash, String previousHash) {}

    /** Gleiches Dokument mit gesetztem integrity.hash. */
    public EvidenceDocument withHash(String hash) {
        return new EvidenceDocument(status, release, specs, changes, aiUsage, knowledge, gaps,
                new Integrity(integrity.hashAlgorithm(), hash, integrity.previousHash()));
    }

    /** Kanonische JSON-Form (Schluessel sortiert, kompakt, UTF-8-tauglich). */
    public String canonicalJson() {
        return EvidenceCanonicalJson.write(toMap());
    }

    private Map<String, Object> toMap() {
        Map<String, Object> hashInput = new LinkedHashMap<>();
        hashInput.put("schema_version", SCHEMA_VERSION);
        hashInput.put("status", status);
        hashInput.put("release", obj("id", release.id(), "built_at", release.builtAt().toString(),
                "built_by", release.builtBy(), "environment", release.environment(),
                "commit_range", obj("from", release.commitFrom(), "to", release.commitTo()),
                "revision", release.revision()));
        hashInput.put("specs", specs.stream().map(EvidenceDocument::specMap).toList());
        hashInput.put("changes", changes.stream().map(EvidenceDocument::changeMap).toList());
        hashInput.put("ai_usage", aiUsage.stream().map(EvidenceDocument::aiUsageMap).toList());
        hashInput.put("knowledge", knowledge.stream()
                .map(k -> obj("page", k.page(), "revision", k.revision())).toList());
        hashInput.put("gaps", gaps.stream()
                .map(g -> obj("code", g.code(), "subject", g.subject(), "reason", g.reason())).toList());

        Map<String, Object> integrityMap = obj("hash_algorithm", integrity.hashAlgorithm(),
                "previous_hash", integrity.previousHash());
        if (integrity.hash() != null) {
            integrityMap.put("hash", integrity.hash());
        }
        hashInput.put("integrity", integrityMap);
        return hashInput;
    }

    private static Map<String, Object> specMap(Spec s) {
        return obj("ref", s.ref(), "version", s.version(), "checksum", s.checksum(),
                "approvals", s.approvals().stream()
                        .map(a -> obj("gate", a.gate(), "by", a.by(), "at", a.at().toString())).toList(),
                "criteria", s.criteria().stream()
                        .map(c -> obj("id", c.id(), "text", c.text(), "evidence", c.evidence())).toList());
    }

    private static Map<String, Object> changeMap(Change c) {
        HumanApproval ha = c.humanApproval();
        ReviewReport rr = c.reviewReport();
        return obj("task_ref", c.taskRef(), "spec_refs", c.specRefs(), "commits", c.commits(),
                "merge", obj("commit", c.mergeCommit(),
                        "human_approval", ha == null ? null : obj("by", ha.by(), "at", ha.at().toString())),
                "review_report", rr == null ? null : obj(
                        "hash", rr.hash(),
                        "findings", obj("critical", rr.findings().critical(), "high", rr.findings().high(),
                                "medium", rr.findings().medium(), "low", rr.findings().low()),
                        "criterion_coverage", rr.criterionCoverage().stream()
                                .map(cc -> obj("criterion_id", cc.criterionId(), "status", cc.status())).toList()),
                "review_feedback", c.reviewFeedback().stream()
                        .map(f -> obj("id", f.id(), "decision", f.decision(), "by", f.by())).toList());
    }

    private static Map<String, Object> aiUsageMap(AiUsage u) {
        return obj("event_id", u.eventId().toString(), "spec_ref", u.specRef(), "task_ref", u.taskRef(),
                "service", u.service(), "model", u.model(), "model_version", u.modelVersion(),
                "data_class", u.dataClass(), "cost_eur", u.costEur(), "occurred_at", u.occurredAt().toString());
    }

    /** Baut eine Map in Einfuegereihenfolge; Werte duerfen null sein. */
    private static Map<String, Object> obj(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }
}
