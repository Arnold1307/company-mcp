package de.papplic.ccr.governance;

import de.papplic.ccr.common.RuleViolationException;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.governance.GovernanceModels.EvalAttestationResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class EvalAttestationGate {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final Clock clock;

    public EvalAttestationResponse record(UUID tenantId, UUID submissionId, String datasetVersion,
                                        boolean passed, String contentSha256, UUID recordedBy) {
        Instant now = Instant.now(clock);
        tenantTx.runVoid(tenantId, () -> jdbc.sql("""
                insert into skill_eval_attestation (
                    id, tenant_id, submission_id, dataset_version, passed, content_sha256, recorded_by, recorded_at)
                values (?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(UUID.randomUUID(), tenantId, submissionId, datasetVersion.trim(),
                        passed, contentSha256, recordedBy, Timestamp.from(now))
                .update());
        return new EvalAttestationResponse(datasetVersion.trim(), passed, contentSha256, now);
    }

    public Optional<EvalAttestationResponse> latest(UUID tenantId, UUID submissionId) {
        return tenantTx.run(tenantId, () -> jdbc.sql("""
                select dataset_version, passed, content_sha256, recorded_at
                from skill_eval_attestation
                where submission_id = ?
                order by recorded_at desc limit 1""")
                .param(submissionId)
                .query((rs, i) -> new EvalAttestationResponse(
                        rs.getString(1), rs.getBoolean(2), rs.getString(3), rs.getTimestamp(4).toInstant()))
                .optional());
    }

    public void requirePassingMatch(UUID tenantId, UUID submissionId, String expectedContentSha256) {
        EvalAttestationResponse att = latest(tenantId, submissionId)
                .orElseThrow(() -> new RuleViolationException("EVAL_ATTESTATION_MISSING",
                        "Freigabe blockiert: Es liegt keine bestandene Eval-Attestation vor."));
        if (!att.passed()) {
            throw new RuleViolationException("EVAL_ATTESTATION_FAILED",
                    "Freigabe blockiert: Die neueste Eval-Attestation ist fehlgeschlagen.");
        }
        if (!expectedContentSha256.equalsIgnoreCase(att.contentSha256())) {
            throw new RuleViolationException("EVAL_ATTESTATION_STALE",
                    "Freigabe blockiert: Die Eval-Attestation gehört zu einem älteren Bundle-Hash.");
        }
    }
}
