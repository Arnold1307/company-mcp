package de.papplic.ccr.governance;

import de.papplic.ccr.common.LineDiff;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.common.events.GovernanceEvents.SubmissionSubmitted;
import de.papplic.ccr.governance.GovernanceModels.*;
import de.papplic.ccr.governance.QualityChecks.CheckRunResult;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillFileRef;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.VersionRef;
import de.papplic.ccr.skillcatalog.SkillVersionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class QualityPipelineService {

    private static final List<CheckStage> STAGE_ORDER = List.of(
            CheckStage.VALIDATE,
            CheckStage.SECURITY,
            CheckStage.LICENSE,
            CheckStage.AI_REVIEW,
            CheckStage.SEMVER,
            CheckStage.DUPLICATES
    );

    private final SubmissionService submissions;
    private final SkillVersionService versionService;
    private final QualityChecks qualityChecks;
    private final QualityScoreCalculator scoreCalculator;
    private final SseBroadcaster sseBroadcaster;
    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final Clock clock;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onSubmissionSubmitted(SubmissionSubmitted event) {
        runPipeline(event.tenantId(), event.submissionId());
    }

    public LiveValidationDto validateLive(String skillName, Map<String, String> files) {
        List<CheckFinding> allFindings = new ArrayList<>();
        allFindings.addAll(qualityChecks.runValidate(skillName, files).findings());
        allFindings.addAll(qualityChecks.runSecurity(files).findings());

        QualityScore score = scoreCalculator.calculate(allFindings);
        boolean valid = allFindings.stream().noneMatch(CheckFinding::blocking);
        return new LiveValidationDto(valid, allFindings.stream().map(QualityPipelineService::toDto).toList(), score);
    }

    public void runPipeline(UUID tenantId, UUID submissionId) {
        log.info("Starting quality pipeline for submission {} in tenant {}", submissionId, tenantId);
        SubmissionView sub = submissions.get(tenantId, submissionId);
        Map<String, String> files = submissions.files(tenantId, submissionId);

        String baseVersion = null;
        Map<String, String> baseFiles = Map.of();
        String diffText = null;

        if (sub.baseVersionId() != null) {
            try {
                VersionRef vr = versionService.versionById(tenantId, sub.baseVersionId());
                baseVersion = vr.version();
                baseFiles = versionService.files(tenantId, sub.baseVersionId()).stream()
                        .collect(Collectors.toMap(SkillFileRef::path, SkillFileRef::content));

                StringBuilder sb = new StringBuilder();
                for (var entry : files.entrySet()) {
                    String baseContent = baseFiles.get(entry.getKey());
                    if (baseContent != null) {
                        var diffLines = LineDiff.diff(baseContent, entry.getValue());
                        if (diffLines.stream().anyMatch(l -> l.kind() != LineDiff.Kind.SAME)) {
                            sb.append("--- ").append(entry.getKey()).append('\n');
                            for (var dl : diffLines) {
                                sb.append(dl.unified()).append('\n');
                            }
                        }
                    } else {
                        sb.append("--- ").append(entry.getKey()).append(" (neu)\n");
                    }
                }
                diffText = sb.toString();
            } catch (Exception e) {
                log.warn("Could not load base version files for submission {}: {}", submissionId, e.getMessage());
            }
        }

        Map<CheckStage, UUID> stageRunIds = tenantTx.runNew(tenantId, () -> {
            jdbc.sql("delete from check_run where submission_id = ?").param(submissionId).update();
            Timestamp now = Timestamp.from(Instant.now(clock));
            Map<CheckStage, UUID> map = new LinkedHashMap<>();
            for (CheckStage stage : STAGE_ORDER) {
                UUID runId = UUID.randomUUID();
                map.put(stage, runId);
                jdbc.sql("""
                        insert into check_run (id, tenant_id, submission_id, stage, status, started_at)
                        values (?, ?, ?, ?, 'PENDING', ?)""")
                        .params(runId, tenantId, submissionId, stage.name(), now)
                        .update();
            }
            return map;
        });

        sseBroadcaster.emit(submissionId, "pipeline_started", Map.of("submissionId", submissionId));

        boolean anyBlocking = false;
        for (CheckStage stage : STAGE_ORDER) {
            UUID runId = stageRunIds.get(stage);
            tenantTx.runVoid(tenantId, () ->
                    jdbc.sql("update check_run set status = 'RUNNING', started_at = ? where id = ?")
                            .params(Timestamp.from(Instant.now(clock)), runId).update());
            sseBroadcaster.emit(submissionId, "stage_started", Map.of("stage", stage.name()));

            CheckRunResult result;
            try {
                final String bv = baseVersion;
                final Map<String, String> bf = baseFiles;
                final String dt = diffText;
                result = switch (stage) {
                    case VALIDATE -> qualityChecks.runValidate(sub.skillName(), files);
                    case SECURITY -> qualityChecks.runSecurity(files);
                    case LICENSE -> qualityChecks.runLicense(files);
                    case AI_REVIEW -> qualityChecks.runAiReview(tenantId, sub.authorId(), sub.skillName(), files, bf);
                    case SEMVER -> qualityChecks.runSemver(tenantId, sub.kind(), sub.proposedVersion(), bv, sub.authorId(), files, dt);
                    case DUPLICATES -> qualityChecks.runDuplicates(tenantId, sub.skillName(), files);
                };
            } catch (Exception ex) {
                log.error("Stage {} failed for submission {}: {}", stage, submissionId, ex.getMessage(), ex);
                result = new CheckRunResult(CheckStatus.FAILED, List.of(new CheckFinding(
                        UUID.randomUUID(), runId, FindingSeverity.CRITICAL, true, null, null,
                        "STAGE_ERROR", "Unerwarteter Fehler bei Stufe " + stage + ": " + ex.getMessage(), null, null)));
            }

            final CheckRunResult finalResult = result;
            if (finalResult.findings().stream().anyMatch(CheckFinding::blocking)) {
                anyBlocking = true;
            }
            tenantTx.runVoid(tenantId, () -> {
                for (CheckFinding f : finalResult.findings()) {
                    jdbc.sql("""
                            insert into check_finding (id, tenant_id, check_run_id, severity, blocking, path, line, rule, message, suggestion, related_skill)
                            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                            .params(UUID.randomUUID(), tenantId, runId, f.severity().name(), f.blocking(),
                                    f.path(), f.line(), f.rule(), f.message(), f.suggestion(), f.relatedSkill())
                            .update();
                }
                jdbc.sql("update check_run set status = ?, finished_at = ? where id = ?")
                        .params(finalResult.status().name(), Timestamp.from(Instant.now(clock)), runId).update();
            });
            sseBroadcaster.emit(submissionId, "stage_finished",
                    Map.of("stage", stage.name(), "status", finalResult.status().name()));
        }

        SubmissionState finalState = anyBlocking ? SubmissionState.CHANGES_REQUESTED : SubmissionState.IN_REVIEW;
        submissions.updateState(tenantId, submissionId, finalState);
        log.info("Quality pipeline completed for submission {}: final state {}", submissionId, finalState);
        sseBroadcaster.emit(submissionId, "pipeline_finished",
                Map.of("submissionId", submissionId, "state", finalState.name()));
    }

    public List<CheckRun> checks(UUID tenantId, UUID submissionId) {
        return tenantTx.run(tenantId, () -> {
            List<Map<String, Object>> runRows = jdbc.sql("""
                    select id, submission_id, stage, status, started_at, finished_at
                    from check_run where submission_id = ?""")
                    .param(submissionId).query().listOfRows();

            List<CheckRun> runs = new ArrayList<>();
            for (var row : runRows) {
                UUID runId = (UUID) row.get("id");
                Timestamp startedAt = (Timestamp) row.get("started_at");
                Timestamp finishedAt = (Timestamp) row.get("finished_at");
                runs.add(new CheckRun(
                        runId,
                        submissionId,
                        CheckStage.valueOf((String) row.get("stage")),
                        CheckStatus.valueOf((String) row.get("status")),
                        startedAt != null ? startedAt.toInstant() : null,
                        finishedAt != null ? finishedAt.toInstant() : null,
                        loadFindingsForRunInTx(runId)));
            }
            runs.sort(Comparator.comparingInt(r -> STAGE_ORDER.indexOf(r.stage())));
            return runs;
        });
    }

    public QualityScore score(UUID tenantId, UUID submissionId) {
        return tenantTx.run(tenantId, () -> {
            List<Map<String, Object>> rows = jdbc.sql("""
                    select cf.id, cf.check_run_id, cf.severity, cf.blocking, cf.path, cf.line, cf.rule, cf.message, cf.suggestion, cf.related_skill
                    from check_finding cf
                    join check_run cr on cr.id = cf.check_run_id
                    where cr.submission_id = ?""")
                    .param(submissionId).query().listOfRows();
            List<CheckFinding> findings = rows.stream().map(this::mapFinding).toList();
            return scoreCalculator.calculate(findings);
        });
    }

    private List<CheckFinding> loadFindingsForRunInTx(UUID checkRunId) {
        return jdbc.sql("""
                select id, check_run_id, severity, blocking, path, line, rule, message, suggestion, related_skill
                from check_finding where check_run_id = ?""")
                .param(checkRunId).query().listOfRows().stream().map(this::mapFinding).toList();
    }

    private CheckFinding mapFinding(Map<String, Object> row) {
        return new CheckFinding(
                (UUID) row.get("id"),
                (UUID) row.get("check_run_id"),
                FindingSeverity.valueOf((String) row.get("severity")),
                Boolean.TRUE.equals(row.get("blocking")),
                (String) row.get("path"),
                row.get("line") != null ? ((Number) row.get("line")).intValue() : null,
                (String) row.get("rule"),
                (String) row.get("message"),
                (String) row.get("suggestion"),
                (UUID) row.get("related_skill"));
    }

    static CheckFindingDto toDto(CheckFinding f) {
        return new CheckFindingDto(
                f.id(), f.severity(), f.blocking(), f.path(), f.line(),
                f.rule(), f.message(), f.suggestion(), f.relatedSkill());
    }
}
