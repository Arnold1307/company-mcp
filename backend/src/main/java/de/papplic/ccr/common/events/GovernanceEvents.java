package de.papplic.ccr.common.events;

import java.util.Map;
import java.util.UUID;

public final class GovernanceEvents {

    private GovernanceEvents() {}

    public enum ActorType { USER, TOKEN, SYSTEM }

    public enum Outcome { SUCCESS, DENIED, FAILURE }

    public record AuditEntry(
            UUID tenantId,
            UUID actorId,
            ActorType actorType,
            String actorDisplay,
            String action,
            String objectType,
            String objectId,
            Outcome outcome,
            Map<String, Object> details
    ) {
        public AuditEntry {
            details = details == null ? Map.of() : Map.copyOf(details);
        }

        public static AuditEntry system(UUID tenantId, String action, String objectType, String objectId, Map<String, Object> details) {
            return new AuditEntry(tenantId, null, ActorType.SYSTEM, "System", action, objectType, objectId, Outcome.SUCCESS, details);
        }
    }

    public interface AuditableEvent {
        UUID tenantId();
        AuditEntry auditEntry();
    }

    public record AiInvoked(
            UUID tenantId, UUID actorId, String purpose, String provider, String model,
            long inputTokens, long outputTokens, String costEur, String outcome
    ) implements AuditableEvent {
        @Override
        public AuditEntry auditEntry() {
            return new AuditEntry(tenantId, actorId, actorId == null ? ActorType.SYSTEM : ActorType.USER, null,
                    "AI_INVOKED", "ai", purpose, "SUCCESS".equals(outcome) ? Outcome.SUCCESS : Outcome.FAILURE,
                    Map.of("purpose", purpose, "provider", provider, "model", model,
                            "inputTokens", inputTokens, "outputTokens", outputTokens, "costEur", costEur));
        }
    }

    public record AiRouteChanged(
            UUID tenantId, UUID actorId, String actorDisplay, String purpose, String provider, String model
    ) implements AuditableEvent {
        @Override
        public AuditEntry auditEntry() {
            return new AuditEntry(tenantId, actorId, ActorType.USER, actorDisplay, "AI_ROUTE_CHANGED",
                    "ai_route", purpose, Outcome.SUCCESS, Map.of("provider", provider, "model", model));
        }
    }

    public record SubmissionSubmitted(
            UUID tenantId, UUID submissionId, String submissionKey, UUID authorId, String authorDisplay,
            String skillName, String proposedVersion
    ) implements AuditableEvent {
        @Override
        public AuditEntry auditEntry() {
            return new AuditEntry(tenantId, authorId, ActorType.USER, authorDisplay, "SUBMISSION_SUBMITTED",
                    "submission", submissionKey, Outcome.SUCCESS,
                    Map.of("skillName", skillName, "version", proposedVersion));
        }
    }

    public record SubmissionApproved(
            UUID tenantId, UUID submissionId, String submissionKey, UUID approverId, String approverDisplay, String basis
    ) implements AuditableEvent {
        @Override
        public AuditEntry auditEntry() {
            return new AuditEntry(tenantId, approverId, ActorType.USER, approverDisplay, "SUBMISSION_APPROVED",
                    "submission", submissionKey, Outcome.SUCCESS, Map.of("basis", basis != null ? basis : ""));
        }
    }

    public record SubmissionChangesRequested(
            UUID tenantId, UUID submissionId, String submissionKey, UUID reviewerId, String reviewerDisplay, String comment
    ) implements AuditableEvent {
        @Override
        public AuditEntry auditEntry() {
            return new AuditEntry(tenantId, reviewerId, ActorType.USER, reviewerDisplay, "SUBMISSION_CHANGES_REQUESTED",
                    "submission", submissionKey, Outcome.SUCCESS, Map.of("comment", comment != null ? comment : ""));
        }
    }

    public record SubmissionRejected(
            UUID tenantId, UUID submissionId, String submissionKey, UUID reviewerId, String reviewerDisplay, String reason
    ) implements AuditableEvent {
        @Override
        public AuditEntry auditEntry() {
            return new AuditEntry(tenantId, reviewerId, ActorType.USER, reviewerDisplay, "SUBMISSION_REJECTED",
                    "submission", submissionKey, Outcome.SUCCESS, Map.of("reason", reason != null ? reason : ""));
        }
    }

    public record SubmissionWithdrawn(
            UUID tenantId, UUID submissionId, String submissionKey, UUID authorId, String authorDisplay
    ) implements AuditableEvent {
        @Override
        public AuditEntry auditEntry() {
            return new AuditEntry(tenantId, authorId, ActorType.USER, authorDisplay, "SUBMISSION_WITHDRAWN",
                    "submission", submissionKey, Outcome.SUCCESS, Map.of());
        }
    }

    public record SkillVersionPublished(
            UUID tenantId, UUID versionId, UUID skillId, String skillName, String version,
            UUID publisherId, String publisherDisplay, String sha256
    ) implements AuditableEvent {
        @Override
        public AuditEntry auditEntry() {
            return new AuditEntry(tenantId, publisherId, ActorType.USER, publisherDisplay, "SKILL_VERSION_PUBLISHED",
                    "skill_version", versionId.toString(), Outcome.SUCCESS,
                    Map.of("skillName", skillName, "version", version, "sha256", sha256));
        }
    }

    public record SkillVersionRevoked(
            UUID tenantId, UUID versionId, UUID skillId, String skillName, String version,
            UUID revokerId, String revokerDisplay, String reason, String fixedByVersion
    ) implements AuditableEvent {
        @Override
        public AuditEntry auditEntry() {
            return new AuditEntry(tenantId, revokerId, ActorType.USER, revokerDisplay, "SKILL_VERSION_REVOKED",
                    "skill_version", versionId.toString(), Outcome.SUCCESS,
                    Map.of("skillName", skillName, "version", version, "reason", reason,
                            "fixedByVersion", fixedByVersion != null ? fixedByVersion : ""));
        }
    }

    public record SkillAdopted(
            UUID tenantId, UUID skillId, String skillName, String version, String versionRange,
            UUID scopeId, UUID teamId, UUID actorId, String actorDisplay
    ) implements AuditableEvent {
        @Override
        public AuditEntry auditEntry() {
            return new AuditEntry(tenantId, actorId, ActorType.USER, actorDisplay, "SKILL_ADOPTED",
                    "skill", skillName, Outcome.SUCCESS,
                    Map.of("range", versionRange, "version", version, "scopeId", scopeId.toString()));
        }
    }

    public record SkillIssueReported(
            UUID tenantId, UUID skillId, String skillName, UUID ownerTeamId, UUID reporterId,
            String reporterDisplay, String text
    ) implements AuditableEvent {
        @Override
        public AuditEntry auditEntry() {
            return new AuditEntry(tenantId, reporterId, ActorType.USER, reporterDisplay, "SKILL_ISSUE_REPORTED",
                    "skill", skillName, Outcome.SUCCESS, Map.of());
        }
    }

    public record SkillActivated(UUID tenantId, UUID skillId, UUID versionId, String version, UUID teamId) {}

    public record AccessDenied(
            UUID tenantId, UUID actorId, String actorDisplay, String action, String objectType, String objectId
    ) implements AuditableEvent {
        @Override
        public AuditEntry auditEntry() {
            return new AuditEntry(tenantId, actorId, actorId == null ? ActorType.SYSTEM : ActorType.USER,
                    actorDisplay, action, objectType, objectId, Outcome.DENIED, Map.of());
        }
    }
}
