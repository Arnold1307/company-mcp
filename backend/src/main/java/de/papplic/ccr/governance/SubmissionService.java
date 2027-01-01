package de.papplic.ccr.governance;

import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.common.ConflictException;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.RuleViolationException;
import de.papplic.ccr.common.SemVer;
import de.papplic.ccr.common.SkillName;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.common.events.GovernanceEvents.*;
import de.papplic.ccr.governance.GovernanceModels.*;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.iam.exception.ForbiddenException;
import de.papplic.ccr.org.OrgModels.ScopeDto;
import de.papplic.ccr.org.OrgModels.ScopeLevel;
import de.papplic.ccr.org.OrgService;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillFileRef;
import de.papplic.ccr.skillcatalog.SkillVersionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class SubmissionService {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final OrgService orgService;
    private final SkillVersionService versionService;
    private final MergeRequestGateway mrGateway;
    private final GitLabProperties gitLabProps;
    private final ApprovalPolicyEvaluator policyEvaluator;
    private final DiffCalculator diffCalculator;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public List<SubmissionDto> list(TprPrincipal principal, String stateFilter, boolean mineOnly) {
        UUID tenantId = principal.tenantId();
        return tenantTx.run(principal, () -> {
            StringBuilder sql = new StringBuilder("""
                    select id, tenant_id, key, kind, skill_name, target_scope_id, category_id, base_version_id,
                           proposed_version, state, author_id, mr_branch, mr_iid, mr_web_url, mr_state, pipeline_status,
                           created_at, submitted_at, decided_at
                    from submission where 1=1""");
            if (stateFilter != null && !stateFilter.isBlank()) {
                sql.append(" and state = :state");
            }
            if (mineOnly) {
                sql.append(" and author_id = :authorId");
            }
            sql.append(" order by created_at desc");

            var spec = jdbc.sql(sql.toString());
            if (stateFilter != null && !stateFilter.isBlank()) {
                spec = spec.param("state", stateFilter.trim().toUpperCase(Locale.ROOT));
            }
            if (mineOnly) {
                spec = spec.param("authorId", principal.userId());
            }

            List<Map<String, Object>> rows = spec.query().listOfRows();
            List<SubmissionDto> result = new ArrayList<>(rows.size());
            for (var row : rows) {
                UUID subId = (UUID) row.get("id");
                Map<String, String> fileMap = filesInTx(subId);
                result.add(toDto(mapView(row, fileMap), orgService.userDisplayName(tenantId, (UUID) row.get("author_id"))));
            }
            return result;
        });
    }

    public SubmissionView get(UUID tenantId, UUID id) {
        return tenantTx.run(tenantId, () -> getInTx(id));
    }

    public SubmissionDto getDto(UUID tenantId, UUID id) {
        SubmissionView v = get(tenantId, id);
        return toDto(v, orgService.userDisplayName(tenantId, v.authorId()));
    }

    public Map<String, String> files(UUID tenantId, UUID submissionId) {
        return tenantTx.run(tenantId, () -> filesInTx(submissionId));
    }

    public SubmissionDto create(TprPrincipal principal, CreateSubmissionRequest req) {
        UUID tenantId = principal.tenantId();
        UUID authorId = principal.userId();
        String skillName = SkillName.of(req.skillName().trim()).value();
        SemVer.parse(req.proposedVersion().trim());

        ScopeDto targetScope = orgService.getScope(tenantId, req.targetScopeId());
        orgService.requireTargetScopeAccess(tenantId, authorId, targetScope);

        Map<String, String> normalizedFiles = normalizeFiles(skillName, req.files());

        UUID createdId = tenantTx.run(principal, () -> {
            UUID subId = UUID.randomUUID();
            Timestamp now = Timestamp.from(Instant.now(clock));
            String nextKey = jdbc.sql("""
                    select 'SUB-' || greatest(
                        nextval('submission_seq'),
                        coalesce((select max(nullif(regexp_replace(key, '^SUB-', ''), '')::bigint)
                                  from submission where key ~ '^SUB-[0-9]+$'), 1000) + 1
                    )""")
                    .query(String.class).single();
            jdbc.sql("""
                    insert into submission (
                        id, tenant_id, key, kind, skill_name, target_scope_id, category_id, base_version_id,
                        proposed_version, state, author_id, content_by, created_at)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT', ?, ?, ?)""")
                    .params(subId, tenantId, nextKey, req.kind().name(), skillName, req.targetScopeId(),
                            req.categoryId(), req.baseVersionId(), req.proposedVersion().trim(), authorId, authorId, now)
                    .update();

            insertFilesInTx(tenantId, subId, normalizedFiles);
            return subId;
        });

        return getDto(tenantId, createdId);
    }

    public SubmissionDto updateFiles(TprPrincipal principal, UUID submissionId, Map<String, String> files) {
        UUID tenantId = principal.tenantId();
        tenantTx.runVoid(principal, () -> {
            SubmissionView sub = getForUpdateInTx(submissionId);
            ensureAuthorOrAdmin(tenantId, principal.userId(), sub);
            if (sub.state() != SubmissionState.DRAFT && sub.state() != SubmissionState.CHANGES_REQUESTED) {
                throw new ConflictException("Dateien können nur im Status DRAFT oder CHANGES_REQUESTED geändert werden.");
            }
            Map<String, String> normalized = normalizeFiles(sub.skillName(), files);
            jdbc.sql("delete from submission_file where submission_id = ?").param(submissionId).update();
            insertFilesInTx(tenantId, submissionId, normalized);
            jdbc.sql("update submission set content_by = ? where id = ?").params(principal.userId(), submissionId).update();
        });
        return getDto(tenantId, submissionId);
    }

    public SubmissionDto submit(TprPrincipal principal, UUID submissionId) {
        UUID tenantId = principal.tenantId();
        SubmissionView sub = tenantTx.run(principal, () -> {
            SubmissionView s = getForUpdateInTx(submissionId);
            ensureAuthorOrAdmin(tenantId, principal.userId(), s);
            if (s.state() != SubmissionState.DRAFT && s.state() != SubmissionState.CHANGES_REQUESTED) {
                throw new ConflictException("Einreichung kann aus Status " + s.state() + " nicht eingereicht werden.");
            }
            if (!s.files().containsKey("SKILL.md")) {
                throw new BadInputException("SKILL.md fehlt in der Einreichung.");
            }

            Timestamp now = Timestamp.from(Instant.now(clock));
            // Every submit starts a new review round: decisions on the previous content no longer count.
            jdbc.sql("update approval set superseded_at = ? where submission_id = ? and superseded_at is null")
                    .params(now, submissionId).update();
            String branch = s.mrBranch();
            Integer mrIid = s.mrIid();
            String mrWebUrl = s.mrWebUrl();
            String mrState = s.mrState();
            String mrProjectPath = gitLabProps.group() + "/skills";

            if (mrIid == null) {
                String authorName = orgService.userDisplayName(tenantId, s.authorId());
                branch = "skill/" + s.skillName() + "-" + s.proposedVersion().replaceAll("[^a-zA-Z0-9.-]", "-");
                MergeRequestInfo mrInfo = mrGateway.open(new NewMergeRequest(
                        mrProjectPath,
                        branch,
                        "feat(skill): " + s.skillName() + " v" + s.proposedVersion() + " (" + s.key() + ")",
                        "Skill Governance Submission " + s.key() + " by " + authorName,
                        s.skillName(),
                        s.files(),
                        s.authorId(),
                        authorName));
                mrIid = mrInfo.iid();
                mrWebUrl = mrInfo.webUrl();
                mrState = mrInfo.state();
                branch = mrInfo.branch();
            } else {
                mrGateway.pushFiles(mrProjectPath, branch, s.skillName(), s.files(),
                        "chore(skill): update " + s.skillName() + " v" + s.proposedVersion());
            }

            jdbc.sql("""
                    update submission
                    set state = 'CHECKING',
                        submitted_at = coalesce(submitted_at, ?),
                        mr_project_path = ?,
                        mr_branch = ?,
                        mr_iid = ?,
                        mr_web_url = ?,
                        mr_state = ?,
                        pipeline_status = 'running',
                        version = version + 1
                    where id = ?""")
                    .params(now, mrProjectPath, branch, mrIid, mrWebUrl, mrState, submissionId)
                    .update();

            return getInTx(submissionId);
        });

        String authorDisplay = orgService.userDisplayName(tenantId, sub.authorId());
        events.publishEvent(new SubmissionSubmitted(
                tenantId, sub.id(), sub.key(), sub.authorId(), authorDisplay,
                sub.skillName(), sub.proposedVersion()));

        return getDto(tenantId, submissionId);
    }

    /**
     * Applies the pipeline result, but only while the submission is still being checked. A submission that was
     * withdrawn in the meantime keeps its state. Returns the state the submission has afterwards.
     */
    public SubmissionState finishChecks(UUID tenantId, UUID submissionId, SubmissionState newState) {
        return tenantTx.run(tenantId, () -> {
            String pipelineStatus = switch (newState) {
                case IN_REVIEW, APPROVED, MERGED -> "success";
                case CHANGES_REQUESTED, REJECTED -> "failed";
                default -> "running";
            };
            jdbc.sql("update submission set state = ?, pipeline_status = ?, version = version + 1 where id = ? and state = 'CHECKING'")
                    .params(newState.name(), pipelineStatus, submissionId)
                    .update();
            return getInTx(submissionId).state();
        });
    }

    public void withdraw(TprPrincipal principal, UUID submissionId) {
        UUID tenantId = principal.tenantId();
        SubmissionView sub = tenantTx.run(principal, () -> {
            SubmissionView s = getForUpdateInTx(submissionId);
            ensureAuthorOrAdmin(tenantId, principal.userId(), s);
            if (s.state() == SubmissionState.MERGED || s.state() == SubmissionState.WITHDRAWN) {
                throw new ConflictException("Einreichung befindet sich bereits im Endstatus " + s.state());
            }
            closeMergeRequestQuietly(s, "withdraw");
            jdbc.sql("""
                    update submission
                    set state = 'WITHDRAWN', mr_state = 'closed', decided_at = ?, version = version + 1
                    where id = ?""")
                    .params(Timestamp.from(Instant.now(clock)), submissionId)
                    .update();
            return s;
        });

        events.publishEvent(new SubmissionWithdrawn(
                tenantId, sub.id(), sub.key(), principal.userId(),
                orgService.userDisplayName(tenantId, principal.userId())));
    }

    public ApprovalStatusDto decide(TprPrincipal principal, UUID submissionId, ApprovalDecisionRequest req) {
        UUID tenantId = principal.tenantId();
        UUID userId = principal.userId();
        ApprovalDecision decision;
        try {
            decision = ApprovalDecision.valueOf(req.decision().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BadInputException("Ungültige Entscheidung: " + req.decision());
        }

        String actorDisplay = orgService.userDisplayName(tenantId, userId);

        // State and files are read under a row lock, so the decision cannot hit a submission that changed meanwhile.
        Decided decided = tenantTx.run(principal, () -> {
            SubmissionView sub = getForUpdateInTx(submissionId);
            if (sub.state() != SubmissionState.IN_REVIEW && sub.state() != SubmissionState.APPROVED) {
                throw new ConflictException("Entscheidungen sind nur im Status IN_REVIEW möglich (aktuell: " + sub.state() + ").");
            }
            ScopeDto targetScope = orgService.getScope(tenantId, sub.targetScopeId());
            if (decision == ApprovalDecision.APPROVE && wroteSharedContentInTx(userId, sub, targetScope)) {
                throw new ForbiddenException("Vier-Augen-Prinzip: Die aktuellen Dateien stammen von dir, freigeben muss sie jemand anderes.");
            }
            ApprovalBasis basis = resolveBasisInTx(tenantId, userId, sub, targetScope, req.basis());
            if (basis == null) {
                throw new ForbiddenException("Keine Berechtigung für diese Freigabe-Rolle (oder Vier-Augen-Prinzip verletzt).");
            }

            jdbc.sql("""
                    insert into approval (id, tenant_id, submission_id, user_id, basis, decision, comment, created_at)
                    values (?, ?, ?, ?, ?, ?, ?, ?)""")
                    .params(UUID.randomUUID(), tenantId, submissionId, userId, basis.name(),
                            decision.name(), req.comment(), Timestamp.from(Instant.now(clock)))
                    .update();

            if (decision == ApprovalDecision.REQUEST_CHANGES) {
                jdbc.sql("update submission set state = 'CHANGES_REQUESTED', version = version + 1 where id = ?")
                        .param(submissionId).update();
            } else if (decision == ApprovalDecision.REJECT) {
                closeMergeRequestQuietly(sub, "reject");
                jdbc.sql("update submission set state = 'REJECTED', mr_state = 'closed', decided_at = ?, version = version + 1 where id = ?")
                        .params(Timestamp.from(Instant.now(clock)), submissionId).update();
            } else {
                List<ApprovalRecord> records = loadApprovalsInTx(submissionId);
                boolean secRisk = policyEvaluator.requiresSecurityChampion(sub.files());
                Set<ApprovalBasis> remaining = policyEvaluator.evaluateRemaining(tenantId, sub, targetScope, records, secRisk);
                if (remaining.isEmpty()) {
                    jdbc.sql("update submission set state = 'APPROVED', version = version + 1 where id = ?")
                            .param(submissionId).update();
                }
            }
            return new Decided(sub, basis);
        });
        SubmissionView sub = decided.submission();
        ApprovalBasis basis = decided.basis();

        switch (decision) {
            case APPROVE -> events.publishEvent(new SubmissionApproved(tenantId, sub.id(), sub.key(), userId, actorDisplay, basis.name()));
            case REQUEST_CHANGES -> events.publishEvent(new SubmissionChangesRequested(tenantId, sub.id(), sub.key(), userId, actorDisplay, req.comment()));
            case REJECT -> events.publishEvent(new SubmissionRejected(tenantId, sub.id(), sub.key(), userId, actorDisplay, req.comment()));
        }

        return approvalStatus(principal, submissionId);
    }

    public ApprovalStatusDto approvalStatus(TprPrincipal principal, UUID submissionId) {
        UUID tenantId = principal.tenantId();
        SubmissionView sub = get(tenantId, submissionId);
        ScopeDto targetScope = orgService.getScope(tenantId, sub.targetScopeId());

        List<ApprovalRecord> records = tenantTx.run(principal, () -> loadApprovalsInTx(submissionId));
        boolean secRisk = policyEvaluator.requiresSecurityChampion(sub.files());
        Set<ApprovalBasis> remaining = policyEvaluator.evaluateRemaining(tenantId, sub, targetScope, records, secRisk);
        boolean canApprove = (sub.state() == SubmissionState.IN_REVIEW)
                && policyEvaluator.canUserApprove(tenantId, principal.userId(), sub, targetScope)
                && !tenantTx.run(principal, () -> wroteSharedContentInTx(principal.userId(), sub, targetScope));

        List<ApprovalDto> dtos = records.stream()
                .map(r -> new ApprovalDto(r.id(), r.userId(), orgService.userDisplayName(tenantId, r.userId()),
                        r.basis(), r.decision(), r.comment(), r.createdAt()))
                .toList();

        return new ApprovalStatusDto(sub.state(), dtos, remaining, secRisk, canApprove);
    }

    public SubmissionDiffDto diff(UUID tenantId, UUID submissionId) {
        SubmissionView sub = get(tenantId, submissionId);
        Map<String, String> baseFiles = Map.of();
        if (sub.baseVersionId() != null) {
            baseFiles = versionService.files(tenantId, sub.baseVersionId()).stream()
                    .collect(Collectors.toMap(SkillFileRef::path, f -> f.content() != null ? f.content() : ""));
        }
        return diffCalculator.compute(baseFiles, sub.files());
    }

    public void markMerged(UUID tenantId, UUID submissionId) {
        tenantTx.runVoid(tenantId, () -> jdbc.sql("""
                update submission
                set state = 'MERGED', mr_state = 'merged', pipeline_status = 'success',
                    decided_at = coalesce(decided_at, ?), version = version + 1
                where id = ?""")
                .params(Timestamp.from(Instant.now(clock)), submissionId).update());
    }

    // -------------------------------------------------------------------------
    // Internal helpers (run inside active tenantTx)
    // -------------------------------------------------------------------------

    private record Decided(SubmissionView submission, ApprovalBasis basis) {}

    /** Nobody approves their own text, even if the submission was created by somebody else. */
    private boolean wroteSharedContentInTx(UUID userId, SubmissionView sub, ScopeDto targetScope) {
        return targetScope.level() != ScopeLevel.PERSONAL
                && jdbc.sql("select count(*) from submission where id = ? and content_by = ?")
                .params(sub.id(), userId).query(Long.class).single() > 0;
    }

    /**
     * Without a requested basis the decision counts for an approval that is still missing and that the user may give.
     * Otherwise a curator could never complete a project submission, which needs the MAINTAINER approval.
     */
    private ApprovalBasis resolveBasisInTx(UUID tenantId, UUID userId, SubmissionView sub, ScopeDto targetScope, String requested) {
        if (requested == null || requested.isBlank()) {
            Set<ApprovalBasis> remaining = policyEvaluator.evaluateRemaining(tenantId, sub, targetScope,
                    loadApprovalsInTx(sub.id()), policyEvaluator.requiresSecurityChampion(sub.files()));
            for (ApprovalBasis missing : remaining) {
                ApprovalBasis basis = policyEvaluator.resolveBasisForUser(tenantId, userId, sub, targetScope, missing.name());
                if (basis != null) {
                    return basis;
                }
            }
        }
        return policyEvaluator.resolveBasisForUser(tenantId, userId, sub, targetScope, requested);
    }

    /** Locks the row until the transaction ends, so that concurrent state changes wait for each other. */
    private SubmissionView getForUpdateInTx(UUID id) {
        jdbc.sql("select id from submission where id = ? for update").param(id).query(UUID.class).optional()
                .orElseThrow(() -> new NotFoundException("Einreichung nicht gefunden: " + id));
        return getInTx(id);
    }

    private SubmissionView getInTx(UUID id) {
        Map<String, Object> row = jdbc.sql("""
                select id, tenant_id, key, kind, skill_name, target_scope_id, category_id, base_version_id,
                       proposed_version, state, author_id, mr_branch, mr_iid, mr_web_url, mr_state, pipeline_status,
                       created_at, submitted_at, decided_at
                from submission where id = ?""")
                .param(id)
                .query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Einreichung nicht gefunden: " + id));
        return mapView(row, filesInTx(id));
    }

    private Map<String, String> filesInTx(UUID submissionId) {
        Map<String, String> files = new LinkedHashMap<>();
        jdbc.sql("""
                select path, content from submission_file
                where submission_id = ?
                order by case when path = 'SKILL.md' then 0 else 1 end, path""")
                .param(submissionId)
                .query(rs -> {
                    files.put(rs.getString(1), rs.getString(2));
                });
        return files;
    }

    private void insertFilesInTx(UUID tenantId, UUID submissionId, Map<String, String> files) {
        for (var entry : files.entrySet()) {
            String path = entry.getKey();
            String content = entry.getValue() != null ? entry.getValue() : "";
            long sizeBytes = content.getBytes(StandardCharsets.UTF_8).length;
            jdbc.sql("""
                    insert into submission_file (tenant_id, submission_id, path, content, media_type, size_bytes)
                    values (?, ?, ?, ?, ?, ?)""")
                    .params(tenantId, submissionId, path, content, guessMediaType(path), sizeBytes)
                    .update();
        }
    }

    /** Decisions of the current review round only. */
    private List<ApprovalRecord> loadApprovalsInTx(UUID submissionId) {
        return jdbc.sql("""
                select id, submission_id, user_id, basis, decision, comment, created_at
                from approval where submission_id = ? and superseded_at is null order by created_at asc""")
                .param(submissionId)
                .query((rs, i) -> new ApprovalRecord(
                        rs.getObject(1, UUID.class),
                        rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class),
                        ApprovalBasis.valueOf(rs.getString(4)),
                        rs.getString(5),
                        rs.getString(6),
                        rs.getTimestamp(7).toInstant()))
                .list();
    }

    private void closeMergeRequestQuietly(SubmissionView sub, String reason) {
        if (sub.mrIid() == null) {
            return;
        }
        try {
            mrGateway.close(gitLabProps.group() + "/skills", sub.mrIid());
        } catch (Exception e) {
            log.warn("Could not close MR {} on {}: {}", sub.mrIid(), reason, e.getMessage());
        }
    }

    private void ensureAuthorOrAdmin(UUID tenantId, UUID userId, SubmissionView sub) {
        if (userId.equals(sub.authorId())) return;
        Set<Role> roles = orgService.userRoles(tenantId, userId);
        if (roles.contains(Role.ADMIN) || roles.contains(Role.PLATFORM_ADMIN) || roles.contains(Role.CURATOR)) {
            return;
        }
        throw new ForbiddenException("Nur der Autor oder ein Administrator darf diese Einreichung ändern.");
    }

    private static Map<String, String> normalizeFiles(String skillName, Map<String, String> raw) {
        if (raw == null || raw.isEmpty()) {
            throw new BadInputException("Mindestens SKILL.md muss angegeben werden.");
        }
        Map<String, String> clean = new LinkedHashMap<>();
        for (var entry : raw.entrySet()) {
            String p = entry.getKey() != null ? entry.getKey().trim() : "";
            if (p.isEmpty() || p.contains("..") || p.startsWith("/") || p.contains("\\")) {
                throw new RuleViolationException("Ungültiger Dateipfad: " + p);
            }
            clean.put(p, entry.getValue() != null ? entry.getValue() : "");
        }
        return clean;
    }

    private static SubmissionView mapView(Map<String, Object> row, Map<String, String> files) {
        Timestamp createdAt = (Timestamp) row.get("created_at");
        Timestamp submittedAt = (Timestamp) row.get("submitted_at");
        Timestamp decidedAt = (Timestamp) row.get("decided_at");
        return new SubmissionView(
                (UUID) row.get("id"),
                (UUID) row.get("tenant_id"),
                (String) row.get("key"),
                SubmissionKind.valueOf((String) row.get("kind")),
                (String) row.get("skill_name"),
                (UUID) row.get("target_scope_id"),
                (UUID) row.get("category_id"),
                (UUID) row.get("base_version_id"),
                (String) row.get("proposed_version"),
                SubmissionState.valueOf((String) row.get("state")),
                (UUID) row.get("author_id"),
                createdAt != null ? createdAt.toInstant() : null,
                submittedAt != null ? submittedAt.toInstant() : null,
                decidedAt != null ? decidedAt.toInstant() : null,
                (String) row.get("mr_branch"),
                row.get("mr_iid") != null ? ((Number) row.get("mr_iid")).intValue() : null,
                (String) row.get("mr_web_url"),
                (String) row.get("mr_state"),
                (String) row.get("pipeline_status"),
                files);
    }

    private static SubmissionDto toDto(SubmissionView v, String authorName) {
        List<SubmissionFileDto> fileDtos = v.files().entrySet().stream()
                .map(e -> new SubmissionFileDto(e.getKey(), e.getValue(),
                        e.getValue().getBytes(StandardCharsets.UTF_8).length))
                .toList();
        return new SubmissionDto(
                v.id(), v.key(), v.kind(), v.skillName(), v.targetScopeId(), v.categoryId(),
                v.baseVersionId(), v.proposedVersion(), v.state(), v.authorId(), authorName,
                v.createdAt(), v.submittedAt(), v.decidedAt(), v.mrBranch(), v.mrIid(),
                v.mrWebUrl(), v.mrState(), v.pipelineStatus(), fileDtos);
    }

    private static String guessMediaType(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".md")) return "text/markdown";
        if (lower.endsWith(".json")) return "application/json";
        if (lower.endsWith(".yml") || lower.endsWith(".yaml")) return "application/yaml";
        if (lower.endsWith(".sh")) return "text/x-shellscript";
        return "text/plain";
    }
}
