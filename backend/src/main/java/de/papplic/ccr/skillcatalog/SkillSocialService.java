package de.papplic.ccr.skillcatalog;

import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.common.LineDiff;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.RuleViolationException;
import de.papplic.ccr.common.SemVer;
import de.papplic.ccr.common.SkillEnums.SkillStatus;
import de.papplic.ccr.common.SkillName;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.common.VersionRange;
import de.papplic.ccr.common.events.GovernanceEvents.SkillIssueReported;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.org.OrgModels.CategoryDto;
import de.papplic.ccr.org.OrgModels.ScopeDto;
import de.papplic.ccr.org.OrgService;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Social features of a skill: watches, likes, comments, ratings and issue reports.
 * Split out of {@link SkillCatalogService}; the REST controller calls this service directly.
 * Visibility of the skill is checked through {@link SkillCatalogService#resolveVisibleOrThrow}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SkillSocialService {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final SkillCatalogService catalog;

    public void setWatch(TprPrincipal principal, String name, String scopeKey, boolean on) {
        SkillRef skill = catalog.resolveVisibleOrThrow(principal, name, scopeKey);
        tenantTx.runVoid(principal, () -> {
            if (on) {
                jdbc.sql("insert into skill_watch (tenant_id, user_id, skill_id, created_at) values (?, ?, ?, ?) on conflict do nothing")
                        .params(principal.tenantId(), principal.userId(), skill.id(), Timestamp.from(Instant.now(clock)))
                        .update();
            } else {
                jdbc.sql("delete from skill_watch where user_id = ? and skill_id = ?")
                        .params(principal.userId(), skill.id())
                        .update();
            }
        });
    }

    public Map<String, Object> toggleLike(TprPrincipal principal, String name, String scopeKey) {
        SkillRef skill = catalog.resolveVisibleOrThrow(principal, name, scopeKey);
        return tenantTx.run(principal, () -> {
            boolean exists = jdbc.sql("select count(*) from skill_like where user_id = ? and skill_id = ?")
                    .params(principal.userId(), skill.id()).query(Integer.class).single() > 0;
            if (exists) {
                jdbc.sql("delete from skill_like where user_id = ? and skill_id = ?")
                        .params(principal.userId(), skill.id()).update();
            } else {
                jdbc.sql("insert into skill_like (tenant_id, user_id, skill_id, created_at) values (?, ?, ?, ?)")
                        .params(principal.tenantId(), principal.userId(), skill.id(), Timestamp.from(Instant.now(clock)))
                        .update();
            }
            long count = jdbc.sql("select count(*) from skill_like where skill_id = ?")
                    .param(skill.id()).query(Long.class).single();
            return Map.of("liked", !exists, "likeCount", count);
        });
    }

    public List<CommentDto> listComments(TprPrincipal principal, String name, String scopeKey) {
        SkillRef skill = catalog.resolveVisibleOrThrow(principal, name, scopeKey);
        return tenantTx.run(principal, () -> jdbc.sql("""
                        select c.id, c.user_id, coalesce(u.display_name, u.username), u.avatar_color, c.content, c.created_at
                        from skill_comment c
                        join app_user u on u.id = c.user_id
                        where c.skill_id = ?
                        order by c.created_at desc""")
                .param(skill.id())
                .query((rs, i) -> new CommentDto(
                        rs.getObject(1, UUID.class),
                        rs.getObject(2, UUID.class),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getTimestamp(6).toInstant()))
                .list());
    }

    public CommentDto addComment(TprPrincipal principal, String name, String scopeKey, CreateCommentRequest req) {
        SkillRef skill = catalog.resolveVisibleOrThrow(principal, name, scopeKey);
        UUID id = UUID.randomUUID();
        Instant now = Instant.now(clock);
        tenantTx.runVoid(principal, () -> jdbc.sql("""
                        insert into skill_comment (id, tenant_id, skill_id, user_id, content, created_at)
                        values (?, ?, ?, ?, ?, ?)""")
                .params(id, principal.tenantId(), skill.id(), principal.userId(), req.content().trim(), Timestamp.from(now))
                .update());
        return listComments(principal, name, scopeKey).stream()
                .filter(c -> c.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    // -------------------------------------------------------------------------
    // Ratings & Issues (Hare-Niemeyer Distribution)
    // -------------------------------------------------------------------------

    private record RatingRow(UUID id, UUID userId, int stars, String comment, boolean anonymous, String version, Instant createdAt) {}

    public RatingPageDto listRatings(TprPrincipal principal, String name, String scopeKey, int page, int size) {
        SkillRef skill = catalog.resolveVisibleOrThrow(principal, name, scopeKey);
        return tenantTx.run(principal, () -> {
            List<RatingRow> all = new ArrayList<>(ratingRowsInTx(skill.id()));
            all.sort(Comparator.comparing((RatingRow r) -> !r.userId().equals(principal.userId())));
            int from = Math.min(page * size, all.size());
            int to = Math.min(from + size, all.size());
            Map<UUID, UserDisplay> users = userDisplayMapInTx();
            return new RatingPageDto(
                    all.subList(from, to).stream().map(r -> toRatingDto(r, principal.userId(), users)).toList(),
                    all.size());
        });
    }

    public RatingSummaryDto ratingSummary(TprPrincipal principal, String name, String scopeKey) {
        SkillRef skill = catalog.resolveVisibleOrThrow(principal, name, scopeKey);
        return tenantTx.run(principal, () -> {
            List<RatingRow> all = ratingRowsInTx(skill.id());
            int[] counts = new int[4];
            for (RatingRow r : all) {
                counts[r.stars() >= 5 ? 0 : r.stars() == 4 ? 1 : r.stars() == 3 ? 2 : 3]++;
            }
            int[] pct = hareNiemeyerPercentages(counts, all.size());
            Optional<RatingRow> featured = all.stream()
                    .filter(r -> r.comment() != null && !r.comment().isBlank())
                    .max(Comparator.comparingInt(RatingRow::stars).thenComparing(RatingRow::createdAt));
            Map<UUID, UserDisplay> users = userDisplayMapInTx();
            return new RatingSummaryDto(
                    avgStars(all), all.size(), pct[0], pct[1], pct[2], pct[3],
                    featured.map(r -> toRatingDto(r, principal.userId(), users)).orElse(null));
        });
    }

    public RatingDto rate(TprPrincipal principal, String name, String scopeKey, RateRequest req) {
        SkillRef skill = catalog.resolveVisibleOrThrow(principal, name, scopeKey);
        return tenantTx.run(principal, () -> {
            String version = (req.version() != null && !req.version().isBlank())
                    ? req.version().trim()
                    : jdbc.sql("""
                                    select version from skill_version
                                    where skill_id = ? and state = 'PUBLISHED' and channel = 'STABLE'
                                    order by version_number desc, published_at desc limit 1""")
                            .param(skill.id()).query(String.class).optional().orElse("1.0.0");
            Timestamp now = Timestamp.from(Instant.now(clock));
            String comment = req.comment() == null || req.comment().isBlank() ? null : req.comment().strip();
            jdbc.sql("""
                            insert into skill_rating (id, tenant_id, skill_id, version, user_id, stars, comment, anonymous, created_at, updated_at)
                            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            on conflict (skill_id, user_id) do update set
                                version = excluded.version,
                                stars = excluded.stars,
                                comment = excluded.comment,
                                anonymous = excluded.anonymous,
                                updated_at = excluded.updated_at""")
                    .params(UUID.randomUUID(), principal.tenantId(), skill.id(), version, principal.userId(),
                            req.stars(), comment, req.anonymous(), now, now)
                    .update();
            List<RatingRow> all = ratingRowsInTx(skill.id());
            jdbc.sql("update skill set rating_avg = ?, rating_count = ? where id = ?")
                    .params(avgStars(all), all.size(), skill.id()).update();
            Map<UUID, UserDisplay> users = userDisplayMapInTx();
            return all.stream()
                    .filter(r -> r.userId().equals(principal.userId()))
                    .findFirst()
                    .map(r -> toRatingDto(r, principal.userId(), users))
                    .orElseThrow();
        });
    }

    public void deleteRating(TprPrincipal principal, String name, String scopeKey) {
        SkillRef skill = catalog.resolveVisibleOrThrow(principal, name, scopeKey);
        tenantTx.runVoid(principal, () -> {
            jdbc.sql("delete from skill_rating where skill_id = ? and user_id = ?")
                    .params(skill.id(), principal.userId()).update();
            List<RatingRow> all = ratingRowsInTx(skill.id());
            jdbc.sql("update skill set rating_avg = ?, rating_count = ? where id = ?")
                    .params(avgStars(all), all.size(), skill.id()).update();
        });
    }

    public void reportIssue(TprPrincipal principal, String name, String scopeKey, String text) {
        SkillRef skill = catalog.resolveVisibleOrThrow(principal, name, scopeKey);
        String display = tenantTx.run(principal, () -> jdbc.sql("select coalesce(display_name, username) from app_user where id = ?")
                .param(principal.userId()).query(String.class).optional().orElse(principal.username()));
        // After the transaction: the listeners write the audit entry and notifications in transactions of their own.
        events.publishEvent(new SkillIssueReported(
                principal.tenantId(), skill.id(), skill.name(), skill.ownerTeamId(),
                principal.userId(), display, text.strip()));
    }

    private List<RatingRow> ratingRowsInTx(UUID skillId) {
        return jdbc.sql("""
                        select id, user_id, stars, comment, anonymous, version, created_at
                        from skill_rating
                        where skill_id = ?
                        order by created_at desc""")
                .param(skillId)
                .query((rs, i) -> new RatingRow(
                        rs.getObject(1, UUID.class),
                        rs.getObject(2, UUID.class),
                        rs.getInt(3),
                        rs.getString(4),
                        rs.getBoolean(5),
                        rs.getString(6),
                        rs.getTimestamp(7).toInstant()))
                .list();
    }

    private record UserDisplay(String name, String teamName) {}

    private Map<UUID, UserDisplay> userDisplayMapInTx() {
        Map<UUID, UserDisplay> map = new HashMap<>();
        jdbc.sql("""
                        select u.id, coalesce(u.display_name, u.username),
                               (select t.name from team_membership tm join team t on t.id = tm.team_id
                                where tm.user_id = u.id order by t.name limit 1)
                        from app_user u""")
                .query(rs -> {
                    map.put((UUID) rs.getObject(1), new UserDisplay(rs.getString(2), rs.getString(3)));
                });
        return map;
    }

    private RatingDto toRatingDto(RatingRow r, UUID viewer, Map<UUID, UserDisplay> users) {
        String author = "Anonym";
        String team = null;
        if (!r.anonymous()) {
            UserDisplay ud = users.get(r.userId());
            if (ud != null) {
                author = ud.name();
                team = ud.teamName();
            }
        }
        return new RatingDto(r.id(), r.stars(), r.comment(), author, team, r.version(), r.createdAt(), r.userId().equals(viewer));
    }

    static int[] hareNiemeyerPercentages(int[] counts, int total) {
        int[] p = new int[counts.length];
        if (total == 0) return p;
        double[] rest = new double[counts.length];
        int sum = 0;
        for (int i = 0; i < counts.length; i++) {
            double exact = counts[i] * 100.0 / total;
            p[i] = (int) Math.floor(exact);
            rest[i] = exact - p[i];
            sum += p[i];
        }
        while (sum < 100) {
            int best = 0;
            for (int i = 1; i < rest.length; i++) {
                if (rest[i] > rest[best]) best = i;
            }
            p[best]++;
            rest[best] = -1;
            sum++;
        }
        return p;
    }

    private static double avgStars(List<RatingRow> rows) {
        if (rows.isEmpty()) return 0;
        double a = rows.stream().mapToInt(RatingRow::stars).average().orElse(0);
        return BigDecimal.valueOf(a).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
