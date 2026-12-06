package de.papplic.ccr.governance;

import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.governance.GovernanceModels.CreateReviewCommentRequest;
import de.papplic.ccr.governance.GovernanceModels.ReviewCommentDto;
import de.papplic.ccr.iam.TprPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Line comments of reviewers on a submission ({@code review_comment}). */
@Service
@RequiredArgsConstructor
public class SubmissionReviewCommentService {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final Clock clock;

    public List<ReviewCommentDto> listComments(UUID tenantId, UUID submissionId) {
        return tenantTx.run(tenantId, () -> jdbc.sql("""
                        select rc.id, rc.submission_id, rc.user_id, coalesce(u.display_name, u.username),
                               rc.path, rc.line, rc.text, rc.resolved, rc.created_at
                        from review_comment rc
                        join app_user u on u.id = rc.user_id
                        where rc.submission_id = ?
                        order by rc.created_at asc""")
                .param(submissionId)
                .query((rs, i) -> new ReviewCommentDto(
                        rs.getObject(1, UUID.class),
                        rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getObject(6) != null ? rs.getInt(6) : null,
                        rs.getString(7),
                        rs.getBoolean(8),
                        rs.getTimestamp(9).toInstant()))
                .list());
    }

    public ReviewCommentDto addComment(TprPrincipal principal, UUID submissionId, CreateReviewCommentRequest req) {
        UUID commentId = UUID.randomUUID();
        tenantTx.runVoid(principal, () -> {
            ensureSubmissionExists(submissionId);
            jdbc.sql("""
                    insert into review_comment (id, tenant_id, submission_id, user_id, path, line, text, resolved, created_at)
                    values (?, ?, ?, ?, ?, ?, ?, false, ?)""")
                    .params(commentId, principal.tenantId(), submissionId, principal.userId(),
                            req.path().trim(), req.line(), req.text().trim(), Timestamp.from(Instant.now(clock)))
                    .update();
        });
        return listComments(principal.tenantId(), submissionId).stream()
                .filter(c -> c.id().equals(commentId))
                .findFirst()
                .orElseThrow();
    }

    public void resolveComment(TprPrincipal principal, UUID submissionId, UUID commentId) {
        tenantTx.runVoid(principal, () -> {
            int updated = jdbc.sql("update review_comment set resolved = true where id = ? and submission_id = ?")
                    .params(commentId, submissionId).update();
            if (updated == 0) {
                throw new NotFoundException("Kommentar nicht gefunden: " + commentId);
            }
        });
    }

    private void ensureSubmissionExists(UUID submissionId) {
        boolean exists = jdbc.sql("select exists(select 1 from submission where id = ?)")
                .param(submissionId)
                .query(Boolean.class)
                .single();
        if (!exists) {
            throw new NotFoundException("Einreichung nicht gefunden: " + submissionId);
        }
    }
}
