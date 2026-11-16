package de.papplic.ccr.governance;

import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.governance.GovernanceModels.NotificationDto;
import de.papplic.ccr.governance.GovernanceModels.NotificationPageDto;
import de.papplic.ccr.governance.GovernanceModels.NotificationType;
import de.papplic.ccr.iam.TprPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class NotificationService {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final NotificationHub hub;
    private final Clock clock;

    public NotificationPageDto list(TprPrincipal principal, boolean unreadOnly, int page, int size) {
        return tenantTx.run(principal, () -> {
            String where = unreadOnly ? "where user_id = ? and read_at is null" : "where user_id = ?";
            List<NotificationDto> items = jdbc.sql(
                    "select id, type, title, body, link, created_at, read_at from notification " + where + """

                            order by created_at desc
                            limit ? offset ?""")
                    .params(principal.userId(), size, page * size)
                    .query((rs, i) -> new NotificationDto(
                            rs.getObject(1, UUID.class),
                            NotificationType.valueOf(rs.getString(2)),
                            rs.getString(3),
                            rs.getString(4),
                            rs.getString(5),
                            rs.getTimestamp(6).toInstant(),
                            rs.getTimestamp(7) != null ? rs.getTimestamp(7).toInstant() : null))
                    .list();

            long total = jdbc.sql("select count(*) from notification " + where)
                    .param(principal.userId()).query(Long.class).single();
            long unread = jdbc.sql("select count(*) from notification where user_id = ? and read_at is null")
                    .param(principal.userId()).query(Long.class).single();

            return new NotificationPageDto(items, unread, total);
        });
    }

    public long unreadCount(TprPrincipal principal) {
        return tenantTx.run(principal, () -> jdbc.sql(
                "select count(*) from notification where user_id = ? and read_at is null")
                .param(principal.userId()).query(Long.class).single());
    }

    public void markRead(TprPrincipal principal, UUID notificationId) {
        tenantTx.runVoid(principal, () -> jdbc.sql("""
                update notification set read_at = coalesce(read_at, ?)
                where id = ? and user_id = ?""")
                .params(Timestamp.from(Instant.now(clock)), notificationId, principal.userId()).update());
    }

    public void markAllRead(TprPrincipal principal) {
        tenantTx.runVoid(principal, () -> jdbc.sql("""
                update notification set read_at = ?
                where user_id = ? and read_at is null""")
                .params(Timestamp.from(Instant.now(clock)), principal.userId()).update());
    }

    public void notify(UUID tenantId, UUID userId, NotificationType type, String title, String body, String link) {
        UUID id = UUID.randomUUID();
        Instant now = Instant.now(clock);
        tenantTx.runVoid(tenantId, () -> jdbc.sql("""
                insert into notification (id, tenant_id, user_id, type, title, body, link, created_at)
                values (?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(id, tenantId, userId, type.name(), title, body, link, Timestamp.from(now))
                .update());
        hub.push(userId, new NotificationDto(id, type, title, body, link, now, null));
    }
}
