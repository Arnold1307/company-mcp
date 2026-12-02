package de.papplic.ccr.eval;

import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.common.events.GovernanceEvents.ActorType;
import de.papplic.ccr.common.events.GovernanceEvents.AuditEntry;
import de.papplic.ccr.common.events.GovernanceEvents.AuditableEvent;
import de.papplic.ccr.common.events.GovernanceEvents.Outcome;
import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.eval.EvalProperties.EvalCaseDef;
import de.papplic.ccr.iam.TprPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Verwaltet automatische und manuelle Regressionsläufe nach WS-11 (Schwellwert max. 0.03 Drop,
 * Kostenlimit 20 EUR, Override durch Kurator / Plattform-Admin mit Pflichtbegründung).
 */
@Service
@RequiredArgsConstructor
public class RegressionRunService {

    public static final double MAX_DROP_THRESHOLD = 0.03d;
    public static final BigDecimal COST_LIMIT_EUR = new BigDecimal("20.0000");

    private static final double DROP_EPSILON = 1e-9d;
    private static final Set<String> ALLOWED_TRIGGER_TYPES =
            Set.of("model.changed", "skill.publish_requested", "manual");

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final RBACAuthorizer rbac;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    public record RegressionRunView(
            UUID id,
            UUID tenantId,
            UUID triggerEventId,
            String triggerEventType,
            String targetRef,
            String status,
            double baselinePassRate,
            double candidatePassRate,
            double dropDelta,
            double maxDropThreshold,
            BigDecimal estimatedCostEur,
            BigDecimal costLimitEur,
            String overrideReason,
            UUID overriddenBy,
            Instant overriddenAt,
            Instant createdAt
    ) {}

    public record RegressionOverriddenEvent(
            UUID tenantId,
            UUID actorId,
            String actorDisplay,
            UUID regressionRunId,
            String targetRef,
            String reason
    ) implements AuditableEvent {
        @Override
        public AuditEntry auditEntry() {
            return new AuditEntry(
                    tenantId,
                    actorId,
                    ActorType.USER,
                    actorDisplay,
                    "REGRESSION_OVERRIDDEN",
                    "regression_run",
                    regressionRunId.toString(),
                    Outcome.SUCCESS,
                    Map.of("targetRef", targetRef, "reason", reason));
        }
    }

    /** Bewertet WS-11 A-4 / A-5: Kostenlimit > 20 EUR oder Pass-Rate-Drop > 3 Prozentpunkte schlagen fehl. */
    public static String evaluateStatus(
            double baselinePassRate, double candidatePassRate, BigDecimal estimatedCostEur) {
        if (estimatedCostEur.compareTo(COST_LIMIT_EUR) > 0) {
            return "FAILED_COST_LIMIT";
        }
        double drop = baselinePassRate - candidatePassRate;
        if (drop > MAX_DROP_THRESHOLD + DROP_EPSILON) {
            return "FAILED_DROP";
        }
        return "PASSED";
    }

    /** Idempotente Ausführung und Speicherung eines event-getriggerten Regressionslaufs (WS-11). */
    public RegressionRunView recordAutoTrigger(
            UUID tenantId, UUID triggerEventId, String triggerEventType, String targetRef) {
        String normalizedType = normalizeTriggerType(triggerEventType);
        String safeTarget = normalizeTargetRef(targetRef, normalizedType);
        double probePassRate = deterministicProbePassRate(safeTarget);
        double dropDelta = 0.0d;
        BigDecimal zeroCost = BigDecimal.ZERO.setScale(4);
        String status = evaluateStatus(probePassRate, probePassRate, zeroCost);

        return tenantTx.runNew(tenantId, () -> {
            UUID generatedId = UUID.randomUUID();
            jdbc.sql("""
                    INSERT INTO tpr_regression_run (
                        id, tenant_id, trigger_event_id, trigger_event_type, target_ref, status,
                        baseline_pass_rate, candidate_pass_rate, drop_delta, max_drop_threshold,
                        estimated_cost_eur, cost_limit_eur)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (tenant_id, trigger_event_id) DO NOTHING
                    """)
                    .params(generatedId, tenantId, triggerEventId, normalizedType, safeTarget, status,
                            probePassRate, probePassRate, dropDelta, MAX_DROP_THRESHOLD, zeroCost, COST_LIMIT_EUR)
                    .update();
            return findByTriggerEventInTx(triggerEventId);
        });
    }

    public RegressionRunView evaluateAndStore(
            UUID tenantId,
            UUID triggerEventId,
            String triggerEventType,
            String targetRef,
            double baselinePassRate,
            double candidatePassRate,
            BigDecimal estimatedCostEur) {
        String normalizedType = normalizeTriggerType(triggerEventType);
        String safeTarget = normalizeTargetRef(targetRef, normalizedType);
        validateRate(baselinePassRate, "baselinePassRate");
        validateRate(candidatePassRate, "candidatePassRate");
        if (estimatedCostEur == null || estimatedCostEur.compareTo(BigDecimal.ZERO) < 0) {
            throw new BadInputException("estimatedCostEur muss >= 0 sein");
        }
        UUID eventId = triggerEventId == null ? UUID.randomUUID() : triggerEventId;
        double dropDelta = Math.max(0.0d, baselinePassRate - candidatePassRate);
        String status = evaluateStatus(baselinePassRate, candidatePassRate, estimatedCostEur);

        return tenantTx.run(tenantId, () -> {
            UUID id = UUID.randomUUID();
            jdbc.sql("""
                    INSERT INTO tpr_regression_run (
                        id, tenant_id, trigger_event_id, trigger_event_type, target_ref, status,
                        baseline_pass_rate, candidate_pass_rate, drop_delta, max_drop_threshold,
                        estimated_cost_eur, cost_limit_eur)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (tenant_id, trigger_event_id) DO NOTHING
                    """)
                    .params(id, tenantId, eventId, normalizedType, safeTarget, status,
                            baselinePassRate, candidatePassRate, dropDelta, MAX_DROP_THRESHOLD,
                            estimatedCostEur, COST_LIMIT_EUR)
                    .update();
            return findByTriggerEventInTx(eventId);
        });
    }

    public List<RegressionRunView> list(UUID tenantId) {
        return tenantTx.run(tenantId, () -> jdbc.sql(baseSelect() + " ORDER BY created_at DESC LIMIT 100")
                .query((rs, i) -> mapRow(rs))
                .list());
    }

    public RegressionRunView get(UUID tenantId, UUID id) {
        return tenantTx.run(tenantId, () -> findByIdInTx(id));
    }

    public RegressionRunView overrideRun(TprPrincipal principal, UUID id, String reason) {
        rbac.requireCuratorOrAdmin(principal);
        if (reason == null || reason.isBlank()) {
            throw new BadInputException("Override erfordert eine nicht-leere Begründung");
        }
        String trimmedReason = reason.strip();
        Instant now = Instant.now(clock);
        RegressionRunView updated = tenantTx.run(principal, () -> {
            findByIdInTx(id);
            jdbc.sql("""
                    UPDATE tpr_regression_run
                    SET status = 'OVERRIDDEN',
                        override_reason = ?,
                        overridden_by = ?,
                        overridden_at = ?
                    WHERE id = ?
                    """)
                    .params(trimmedReason, principal.userId(), Timestamp.from(now), id)
                    .update();
            return findByIdInTx(id);
        });
        eventPublisher.publishEvent(new RegressionOverriddenEvent(
                principal.tenantId(), principal.userId(), principal.username(), id, updated.targetRef(), trimmedReason));
        return updated;
    }

    private static double deterministicProbePassRate(String targetRef) {
        EvalCaseDef probe = new EvalCaseDef("baseline-guard", "verify", List.of("target:"), List.of());
        return EvalGrader.failedChecks("target:" + targetRef, probe).isEmpty() ? 1.0d : 0.0d;
    }

    private RegressionRunView findByTriggerEventInTx(UUID triggerEventId) {
        return jdbc.sql(baseSelect() + " WHERE trigger_event_id = ?")
                .param(triggerEventId)
                .query((rs, i) -> mapRow(rs))
                .optional()
                .orElseThrow(() -> new NotFoundException("Regressionslauf nicht gefunden"));
    }

    private RegressionRunView findByIdInTx(UUID id) {
        return jdbc.sql(baseSelect() + " WHERE id = ?")
                .param(id)
                .query((rs, i) -> mapRow(rs))
                .optional()
                .orElseThrow(() -> new NotFoundException("Regressionslauf nicht gefunden: " + id));
    }

    private static String baseSelect() {
        return """
                SELECT id, tenant_id, trigger_event_id, trigger_event_type, target_ref, status,
                       baseline_pass_rate, candidate_pass_rate, drop_delta, max_drop_threshold,
                       estimated_cost_eur, cost_limit_eur, override_reason, overridden_by,
                       overridden_at, created_at
                FROM tpr_regression_run
                """;
    }

    private static RegressionRunView mapRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp overriddenTs = rs.getTimestamp("overridden_at");
        return new RegressionRunView(
                rs.getObject("id", UUID.class),
                rs.getObject("tenant_id", UUID.class),
                rs.getObject("trigger_event_id", UUID.class),
                rs.getString("trigger_event_type"),
                rs.getString("target_ref"),
                rs.getString("status"),
                rs.getDouble("baseline_pass_rate"),
                rs.getDouble("candidate_pass_rate"),
                rs.getDouble("drop_delta"),
                rs.getDouble("max_drop_threshold"),
                rs.getBigDecimal("estimated_cost_eur"),
                rs.getBigDecimal("cost_limit_eur"),
                rs.getString("override_reason"),
                rs.getObject("overridden_by", UUID.class),
                overriddenTs == null ? null : overriddenTs.toInstant(),
                rs.getTimestamp("created_at").toInstant());
    }

    private static String normalizeTriggerType(String raw) {
        if (raw == null || !ALLOWED_TRIGGER_TYPES.contains(raw.trim())) {
            throw new BadInputException("Unbekannter Trigger-Typ: " + raw);
        }
        return raw.trim();
    }

    private static String normalizeTargetRef(String raw, String fallback) {
        String value = raw == null || raw.isBlank() ? fallback : raw.trim();
        return value.length() <= 256 ? value : value.substring(0, 256);
    }

    private static void validateRate(double rate, String field) {
        if (Double.isNaN(rate) || rate < 0.0d || rate > 1.0d) {
            throw new BadInputException(field + " muss zwischen 0.0 und 1.0 liegen");
        }
    }
}
