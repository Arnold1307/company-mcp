package de.papplic.ccr.governance;

import de.papplic.ccr.common.LineDiff;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class GovernanceModels {

    private GovernanceModels() {}

    // -------------------------------------------------------------------------
    // Enums
    // -------------------------------------------------------------------------

    public enum SubmissionKind { NEW, UPDATE, PROMOTE, DEPRECATE }

    public enum SubmissionState {
        DRAFT, CHECKING, CHANGES_REQUESTED, IN_REVIEW, APPROVED, MERGED, REJECTED, WITHDRAWN
    }

    public enum ApprovalBasis { CURATOR, MAINTAINER, SECURITY_CHAMPION, OWNER }

    public enum ApprovalDecision { APPROVE, REQUEST_CHANGES, REJECT }

    public enum CheckStage { VALIDATE, SECURITY, LICENSE, AI_REVIEW, SEMVER, DUPLICATES }

    public enum CheckStatus { PENDING, RUNNING, PASSED, FAILED, UNAVAILABLE, SKIPPED }

    public enum FindingSeverity { INFO, LOW, MEDIUM, HIGH, CRITICAL }

    public enum TrafficLight { GREEN, YELLOW, RED }

    public enum NotificationType { APPROVAL_NEEDED, SUBMISSION_READY, CHANGES_REQUESTED, UPDATE_AVAILABLE, REVOCATION, ISSUE_REPORTED }

    // -------------------------------------------------------------------------
    // Source / Merge Requests
    // -------------------------------------------------------------------------

    public record NewMergeRequest(
            String projectPath,
            String branch,
            String title,
            String description,
            String skillName,
            Map<String, String> files,
            UUID authorId,
            String authorName
    ) {}

    public record MergeRequestInfo(
            String projectPath,
            String branch,
            int iid,
            String webUrl,
            String state
    ) {}

    public record MergeRequestStatus(String mrState, String pipelineStatus) {}

    // -------------------------------------------------------------------------
    // Submissions, Approvals, Reviews & Diffs
    // -------------------------------------------------------------------------

    public record SubmissionView(
            UUID id,
            UUID tenantId,
            String key,
            SubmissionKind kind,
            String skillName,
            UUID targetScopeId,
            UUID categoryId,
            UUID baseVersionId,
            String proposedVersion,
            SubmissionState state,
            UUID authorId,
            Instant createdAt,
            Instant submittedAt,
            Instant decidedAt,
            String mrBranch,
            Integer mrIid,
            String mrWebUrl,
            String mrState,
            String pipelineStatus,
            Map<String, String> files
    ) {}

    public record SubmissionFileDto(String path, String content, long sizeBytes) {}

    public record SubmissionDto(
            UUID id,
            String key,
            SubmissionKind kind,
            String skillName,
            UUID targetScopeId,
            UUID categoryId,
            UUID baseVersionId,
            String proposedVersion,
            SubmissionState state,
            UUID authorId,
            String authorName,
            Instant createdAt,
            Instant submittedAt,
            Instant decidedAt,
            String mrBranch,
            Integer mrIid,
            String mrWebUrl,
            String mrState,
            String pipelineStatus,
            List<SubmissionFileDto> files
    ) {}

    public record CreateSubmissionRequest(
            @NotNull SubmissionKind kind,
            @NotBlank String skillName,
            @NotNull UUID targetScopeId,
            UUID categoryId,
            UUID baseVersionId,
            @NotBlank String proposedVersion,
            Map<String, String> files
    ) {}

    public record UpdateFilesRequest(@NotNull Map<String, String> files) {}

    public record ApprovalRecord(
            UUID id,
            UUID submissionId,
            UUID userId,
            ApprovalBasis basis,
            String decision,
            String comment,
            Instant createdAt
    ) {}

    public record ApprovalDto(
            UUID id,
            UUID userId,
            String userDisplayName,
            ApprovalBasis basis,
            String decision,
            String comment,
            Instant createdAt
    ) {}

    public record ApprovalStatusDto(
            SubmissionState submissionState,
            List<ApprovalDto> approvals,
            Set<ApprovalBasis> remainingRequired,
            boolean requiresSecurityChampion,
            boolean canApprove
    ) {}

    public record ApprovalDecisionRequest(
            @NotBlank String decision,
            String basis,
            String comment
    ) {}

    public record ReviewCommentDto(
            UUID id,
            UUID submissionId,
            UUID userId,
            String userDisplayName,
            String path,
            Integer line,
            String text,
            boolean resolved,
            Instant createdAt
    ) {}

    public record CreateReviewCommentRequest(
            @NotBlank String path,
            Integer line,
            @NotBlank String text
    ) {}

    public record FileDiffDto(String path, String status, String unifiedDiff, List<LineDiff.Line> lines) {}

    public record SubmissionDiffDto(List<FileDiffDto> files) {}

    public record DraftSkillRequest(
            @NotBlank @Pattern(regexp = "^[a-z0-9-]+$") String name,
            @NotBlank String role,
            @NotBlank String category,
            @NotBlank String description,
            String example
    ) {}

    public record DraftSkillResponse(String skillMd, String changelog) {}

    // -------------------------------------------------------------------------
    // Quality Pipeline & Checks
    // -------------------------------------------------------------------------

    public record CheckFinding(
            UUID id,
            UUID checkRunId,
            FindingSeverity severity,
            boolean blocking,
            String path,
            Integer line,
            String rule,
            String message,
            String suggestion,
            UUID relatedSkill
    ) {}

    public record CheckRun(
            UUID id,
            UUID submissionId,
            CheckStage stage,
            CheckStatus status,
            Instant startedAt,
            Instant finishedAt,
            List<CheckFinding> findings
    ) {}

    public record QualityScore(int score, TrafficLight light, int blockingCount, int findingCount) {}

    public record CheckFindingDto(
            UUID id,
            FindingSeverity severity,
            boolean blocking,
            String path,
            Integer line,
            String rule,
            String message,
            String suggestion,
            UUID relatedSkill
    ) {}

    public record CheckRunDto(
            UUID id,
            UUID submissionId,
            CheckStage stage,
            CheckStatus status,
            Instant startedAt,
            Instant finishedAt,
            List<CheckFindingDto> findings
    ) {}

    public record LiveValidationRequest(
            @NotBlank String skillName,
            @NotEmpty Map<String, String> files
    ) {}

    public record LiveValidationDto(boolean valid, List<CheckFindingDto> findings, QualityScore score) {}

    // -------------------------------------------------------------------------
    // Release, Eval Attestation, Impact & Revocation
    // -------------------------------------------------------------------------

    public record EvalAttestationRequest(@NotBlank String datasetVersion, @NotNull Boolean passed) {}

    public record EvalAttestationResponse(String datasetVersion, boolean passed, String contentSha256, Instant recordedAt) {}

    public record ImpactAnalysisDto(
            UUID versionId,
            String skillName,
            String version,
            long totalInstallations,
            long exactPins,
            long rangePins,
            Map<String, Long> installationsByScope,
            long recentActivations7Days
    ) {}

    public record RevokeRequest(@NotBlank String reason, String fixedByVersion) {}

    public record PublishResultDto(
            UUID versionId,
            UUID skillId,
            String version,
            String sha256,
            UUID tprItemId,
            UUID tprVersionId
    ) {}

    // -------------------------------------------------------------------------
    // Installations, Manifest & Context Budget
    // -------------------------------------------------------------------------

    public record InstallSkillRequest(@NotNull UUID skillId, String versionRange) {}

    public record UpdateRangeRequest(@NotBlank String versionRange) {}

    public record InstalledSkillDto(
            UUID id,
            UUID skillId,
            String skillName,
            String category,
            String versionRange,
            String resolvedVersion,
            String channel,
            boolean isRevoked,
            String fixedByVersion,
            boolean hasUpdate,
            String latestCompatibleVersion,
            Instant installedAt,
            String source
    ) {}

    public record SkillUpdateItemDto(
            UUID installationId,
            UUID skillId,
            String skillName,
            String currentVersion,
            String latestVersion,
            String updateType,
            boolean isRevoked,
            String fixedByVersion
    ) {}

    public record ProjectUpdatesDto(int totalInstalled, int updatesAvailable, int revokedCount, List<SkillUpdateItemDto> items) {}

    public record ManifestPreviewDto(String kanonYaml, String lockYaml) {}

    public record SkillBudgetItemDto(String skillName, String version, int descriptionLength, int estimatedTokens) {}

    public record ContextBudgetDto(int skillCount, int totalEstimatedTokens, int limitTokens, boolean overBudget, List<SkillBudgetItemDto> items) {}

    public record McpConfigDto(String projectKey, String mcpUrl, String jsonSnippet) {}

    // -------------------------------------------------------------------------
    // Notifications, Governance Audit, Insights & Skill Executions
    // -------------------------------------------------------------------------

    public record NotificationDto(
            UUID id,
            NotificationType type,
            String title,
            String body,
            String link,
            Instant createdAt,
            Instant readAt
    ) {}

    public record NotificationPageDto(List<NotificationDto> items, long unreadCount, long totalElements) {}

    public record AuditChainStatusDto(boolean valid, long checked, Long firstBrokenSeq) {}

    public record GovernanceAuditEventDto(
            UUID id,
            long seq,
            Instant ts,
            UUID actorId,
            String actorType,
            String actorDisplay,
            String action,
            String objectType,
            String objectId,
            String outcome,
            String detailsJson,
            String prevHash,
            String hash
    ) {}

    public record HubMetricsDto(
            int totalSkills,
            int weeklyActiveUsers,
            int totalInstallations,
            int submissionsInReview
    ) {}

    public record SkillExecutionResultDto(
            UUID executionId,
            UUID skillId,
            String skillName,
            String version,
            String resultStatus,
            String resultData,
            Integer executionTimeMs,
            Instant createdAt
    ) {}

    public record SkillRecommendationDto(
            UUID skillId,
            String name,
            String category,
            double rating,
            long executionCount,
            double score
    ) {}
}
