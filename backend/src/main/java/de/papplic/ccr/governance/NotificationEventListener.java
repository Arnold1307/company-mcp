package de.papplic.ccr.governance;

import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.common.events.GovernanceEvents.*;
import de.papplic.ccr.governance.GovernanceModels.NotificationType;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.org.OrgService;
import de.papplic.ccr.skillcatalog.SkillCatalogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Component
@RequiredArgsConstructor
@Slf4j
public class NotificationEventListener {

    private final NotificationService notifications;
    private final OrgService orgService;
    private final SkillCatalogService catalogService;
    private final JdbcClient jdbc;
    private final TenantTx tenantTx;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onSubmissionSubmitted(SubmissionSubmitted e) {
        try {
            List<UUID> reviewers = orgService.userIdsWithAnyRole(e.tenantId(),
                    Role.CURATOR, Role.REVIEWER, Role.ADMIN, Role.PLATFORM_ADMIN);
            for (UUID uid : reviewers) {
                if (!uid.equals(e.authorId())) {
                    notifications.notify(
                            e.tenantId(), uid, NotificationType.APPROVAL_NEEDED,
                            "Neue Einreichung zur Prüfung: " + e.skillName() + " v" + e.proposedVersion(),
                            e.authorDisplay() + " hat " + e.submissionKey() + " eingereicht.",
                            "/admin/submissions/" + e.submissionId());
                }
            }
        } catch (Exception ex) {
            log.debug("Notification failed on SubmissionSubmitted: {}", ex.getMessage());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onChangesRequested(SubmissionChangesRequested e) {
        try {
            var sub = jdbcQueryAuthor(e.tenantId(), e.submissionId());
            if (sub != null) {
                notifications.notify(
                        e.tenantId(), sub, NotificationType.CHANGES_REQUESTED,
                        "Änderungen angefordert: " + e.submissionKey(),
                        e.reviewerDisplay() + ": " + (e.comment() != null ? e.comment() : "Bitte prüfen."),
                        "/admin/submissions/" + e.submissionId());
            }
        } catch (Exception ex) {
            log.debug("Notification failed on SubmissionChangesRequested: {}", ex.getMessage());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onVersionPublished(SkillVersionPublished e) {
        try {
            List<UUID> watchers = catalogService.watchers(e.tenantId(), e.skillId());
            for (UUID uid : watchers) {
                if (!uid.equals(e.publisherId())) {
                    notifications.notify(
                            e.tenantId(), uid, NotificationType.UPDATE_AVAILABLE,
                            "Neue Version verfügbar: " + e.skillName() + " v" + e.version(),
                            "Veröffentlicht von " + e.publisherDisplay(),
                            "/admin/skills/" + e.skillName());
                }
            }
        } catch (Exception ex) {
            log.debug("Notification failed on SkillVersionPublished: {}", ex.getMessage());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onVersionRevoked(SkillVersionRevoked e) {
        try {
            Set<UUID> recipients = new LinkedHashSet<>(catalogService.watchers(e.tenantId(), e.skillId()));
            List<UUID> admins = orgService.userIdsWithAnyRole(e.tenantId(), Role.ADMIN, Role.PLATFORM_ADMIN, Role.CURATOR);
            recipients.addAll(admins);
            String fixNote = (e.fixedByVersion() != null && !e.fixedByVersion().isBlank())
                    ? " Empfohlene Version: " + e.fixedByVersion() : "";
            for (UUID uid : recipients) {
                notifications.notify(
                        e.tenantId(), uid, NotificationType.REVOCATION,
                        "Version gesperrt: " + e.skillName() + " v" + e.version(),
                        "Grund: " + e.reason() + fixNote,
                        "/admin/skills/" + e.skillName());
            }
        } catch (Exception ex) {
            log.debug("Notification failed on SkillVersionRevoked: {}", ex.getMessage());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onIssueReported(SkillIssueReported e) {
        try {
            Set<UUID> recipients = new LinkedHashSet<>();
            if (e.ownerTeamId() != null) {
                List<UUID> teamMembers = tenantTx.run(e.tenantId(), () -> jdbc.sql(
                        "select user_id from team_membership where team_id = ?")
                        .param(e.ownerTeamId()).query(UUID.class).list());
                recipients.addAll(teamMembers);
            }
            if (recipients.isEmpty()) {
                recipients.addAll(orgService.userIdsWithAnyRole(e.tenantId(), Role.CURATOR, Role.ADMIN));
            }
            for (UUID uid : recipients) {
                if (!uid.equals(e.reporterId())) {
                    notifications.notify(
                            e.tenantId(), uid, NotificationType.ISSUE_REPORTED,
                            "Problem gemeldet bei Skill: " + e.skillName(),
                            e.reporterDisplay() + ": " + e.text(),
                            "/admin/skills/" + e.skillName());
                }
            }
        } catch (Exception ex) {
            log.debug("Notification failed on SkillIssueReported: {}", ex.getMessage());
        }
    }

    private UUID jdbcQueryAuthor(UUID tenantId, UUID submissionId) {
        return tenantTx.run(tenantId, () -> jdbc.sql("select author_id from submission where id = ?")
                .param(submissionId).query(UUID.class).optional().orElse(null));
    }
}
