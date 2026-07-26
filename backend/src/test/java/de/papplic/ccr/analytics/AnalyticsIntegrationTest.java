package de.papplic.ccr.analytics;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.iam.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration coverage for the dashboard analytics backend (Stage 2, Task 11).
 *
 * <h2>Fixture strategy</h2>
 * All telemetry fixtures are written into a fixed <em>historical</em> window
 * (2020-01-01 … 2020-01-03) that no other test in the suite touches, and the
 * window is wiped before each test. The Testcontainers Postgres instance is
 * shared across test classes, so range-scoped assertions must not depend on
 * events other classes record "now"; all-time assertions therefore use
 * lower-bound (>=) checks instead of exact equality.
 *
 * <h2>Reading tpr_usage in tests</h2>
 * {@code tpr_usage} carries {@code FORCE ROW LEVEL SECURITY}, so every direct
 * read/write below runs inside a transaction that first activates the tenant
 * context — reading it without one silently returns zero rows (see finding F3
 * in the Stage 2 plan).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AnalyticsIntegrationTest extends BaseIntegrationTest {

    private static final LocalDate DAY_1 = LocalDate.of(2020, 1, 1);
    private static final LocalDate DAY_2 = LocalDate.of(2020, 1, 2);
    private static final LocalDate DAY_3 = LocalDate.of(2020, 1, 3);

    /** Guard window that the fixture owns exclusively and clears before each test. */
    private static final Instant WINDOW_START = LocalDate.of(2019, 1, 1).atStartOfDay(ZoneOffset.UTC).toInstant();
    private static final Instant WINDOW_END = LocalDate.of(2021, 1, 1).atStartOfDay(ZoneOffset.UTC).toInstant();

    // Item/version pairs used by the fixture. The version id suffix always mirrors
    // the item id suffix in V2 seed data. Note that seed item #8 is *also* named
    // "company-style-guide" (bob's USER-scoped override), so the fixture avoids it
    // and uses "shop-deploy" instead to keep name-based assertions unambiguous.
    private static final UUID ITEM_SHOP_DEPLOY = TestSeeds.ITEM_SHOP_DEPLOY;
    private static final UUID VERSION_SHOP_DEPLOY = UUID.fromString("17171717-0000-4000-8000-000000000005");
    private static final UUID ITEM_CAROL_SNIPPET = TestSeeds.ITEM_CAROL_SNIPPET;
    private static final UUID VERSION_CAROL_SNIPPET = UUID.fromString("17171717-0000-4000-8000-000000000007");

    @Autowired WebTestClient client;
    @Autowired AnalyticsService analyticsService;
    @Autowired TenantContext tenantContext;
    @Autowired TransactionTemplate transactionTemplate;

    @PersistenceContext EntityManager entityManager;

    @BeforeEach
    void seedUsageFixture() {
        transactionTemplate.execute(status -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            entityManager.createNativeQuery("""
                            DELETE FROM tpr_usage
                            WHERE created_at >= :windowStart AND created_at < :windowEnd
                            """)
                    .setParameter("windowStart", WINDOW_START)
                    .setParameter("windowEnd", WINDOW_END)
                    .executeUpdate();
            return null;
        });

        // company-style-guide: 5 events / 2 distinct users -> rank 1
        recordEvents(TestSeeds.USER_ALICE, TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT,
                TestSeeds.VERSION_COMPANY_STYLE_GUIDE, DAY_1, 3);
        recordEvents(TestSeeds.USER_BOB, TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT,
                TestSeeds.VERSION_COMPANY_STYLE_GUIDE, DAY_2, 2);
        // shop-deploy: 3 events / bob only -> rank 2
        recordEvents(TestSeeds.USER_BOB, ITEM_SHOP_DEPLOY, VERSION_SHOP_DEPLOY, DAY_3, 3);
        // security-scanner: 2 events / alice only -> rank 3
        recordEvents(TestSeeds.USER_ALICE, TestSeeds.ITEM_SECURITY_SCANNER,
                TestSeeds.VERSION_SECURITY_SCANNER, DAY_1, 2);
        // carol-snippet: 1 event / carol only -> rank 4
        recordEvents(TestSeeds.USER_CAROL, ITEM_CAROL_SNIPPET, VERSION_CAROL_SNIPPET, DAY_3, 1);
    }

    // ------------------------------------------------------------------ tests

    @Test
    void topItems_requiresAuth() {
        client.get().uri("/api/v1/analytics/top-items")
                .exchange()
                .expectStatus().isUnauthorized();

        // The whole namespace is gated, not just this one route.
        client.get().uri("/api/v1/analytics/stats").exchange().expectStatus().isUnauthorized();
        client.get().uri("/api/v1/analytics/daily-activity").exchange().expectStatus().isUnauthorized();
        client.get().uri("/api/v1/analytics/user-activity").exchange().expectStatus().isUnauthorized();
    }

    @Test
    void topItems_returnsRankedItems() {
        client.get().uri("/api/v1/analytics/top-items?limit=10&from=2020-01-01&to=2020-01-03")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(4)
                .jsonPath("$[0].itemName").isEqualTo("company-style-guide")
                .jsonPath("$[0].eventCount").isEqualTo(5)
                .jsonPath("$[0].uniqueUsers").isEqualTo(2)
                .jsonPath("$[0].itemType").isEqualTo("PROMPT")
                .jsonPath("$[1].itemName").isEqualTo("shop-deploy")
                .jsonPath("$[1].eventCount").isEqualTo(3)
                .jsonPath("$[2].itemName").isEqualTo("security-scanner")
                .jsonPath("$[2].eventCount").isEqualTo(2)
                .jsonPath("$[2].uniqueUsers").isEqualTo(1)
                .jsonPath("$[3].eventCount").isEqualTo(1);

        // The limit is honoured and keeps the ranking prefix.
        List<ItemUsageStat> topTwo =
                analyticsService.getTopItems(TestSeeds.TENANT_PAPPLIC, 2, DAY_1, DAY_3);
        assertThat(topTwo).hasSize(2);
        assertThat(topTwo.get(0).eventCount()).isEqualTo(5);
        assertThat(topTwo.get(1).eventCount()).isEqualTo(3);
    }

    @Test
    void topItems_respectsRLS() {
        // Identical query, two tenant contexts. The seeded tenant sees its events;
        // an unrelated tenant id sees none, because the FORCE-RLS policy on
        // tpr_usage / tpr_item filters every row before the aggregate runs — the
        // SQL itself carries no tenant_id predicate.
        List<ItemUsageStat> ownTenant =
                analyticsService.getTopItems(TestSeeds.TENANT_PAPPLIC, 10, DAY_1, DAY_3);
        List<ItemUsageStat> foreignTenant =
                analyticsService.getTopItems(UUID.randomUUID(), 10, DAY_1, DAY_3);

        assertThat(ownTenant).isNotEmpty();
        assertThat(foreignTenant).isEmpty();

        assertThat(analyticsService.getDailyActivity(UUID.randomUUID(), DAY_1, DAY_3)).isEmpty();
        assertThat(analyticsService.getUserActivity(UUID.randomUUID(), TestSeeds.USER_ALICE, 10)).isEmpty();
        assertThat(analyticsService.getTotalStats(UUID.randomUUID()))
                .isEqualTo(new TotalStats(0, 0, 0, 0, 0));
    }

    @Test
    void dailyActivity_returnsCountsPerDay() {
        client.get().uri("/api/v1/analytics/daily-activity?from=2020-01-01&to=2020-01-03")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(3)
                .jsonPath("$[0].date").isEqualTo("2020-01-01")
                .jsonPath("$[0].eventCount").isEqualTo(5)   // 3 alice style-guide + 2 alice scanner
                .jsonPath("$[1].date").isEqualTo("2020-01-02")
                .jsonPath("$[1].eventCount").isEqualTo(2)   // 2 bob style-guide
                .jsonPath("$[2].date").isEqualTo("2020-01-03")
                .jsonPath("$[2].eventCount").isEqualTo(4);  // 3 bob own guide + 1 carol snippet

        // The end date is inclusive: dropping it from the range drops its bucket.
        List<DailyActivity> narrowed =
                analyticsService.getDailyActivity(TestSeeds.TENANT_PAPPLIC, DAY_1, DAY_2);
        assertThat(narrowed).extracting(DailyActivity::date).containsExactly(DAY_1, DAY_2);
        assertThat(narrowed).extracting(DailyActivity::eventCount).containsExactly(5L, 2L);
    }

    @Test
    void dailyActivity_emptyRange_returnsEmpty() {
        // A range with no events yields an empty series, not an error.
        client.get().uri("/api/v1/analytics/daily-activity?from=2019-01-01&to=2019-01-31")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(0);

        // An inverted range degrades to empty as well rather than throwing.
        assertThat(analyticsService.getDailyActivity(TestSeeds.TENANT_PAPPLIC, DAY_3, DAY_1)).isEmpty();
        assertThat(analyticsService.getTopItems(TestSeeds.TENANT_PAPPLIC, 10, DAY_3, DAY_1)).isEmpty();
    }

    @Test
    void userActivity_showsOnlyOwnActivity() {
        // Carol produced exactly one event, on her personal snippet.
        List<ItemUsageStat> carol =
                analyticsService.getUserActivity(TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_CAROL, 10);

        assertThat(carol).extracting(ItemUsageStat::itemName).contains("carol-snippet");
        assertThat(carol).extracting(ItemUsageStat::itemName)
                .doesNotContain("shop-deploy", "security-scanner", "company-style-guide");
        assertThat(carol).allSatisfy(stat -> assertThat(stat.uniqueUsers()).isEqualTo(1));

        // Bob's roll-up is disjoint from carol's on her personal item, and the
        // counts are his alone (2 of the 5 company-style-guide events).
        List<ItemUsageStat> bob =
                analyticsService.getUserActivity(TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_BOB, 10);
        assertThat(bob).extracting(ItemUsageStat::itemName).doesNotContain("carol-snippet");
        assertThat(bob).extracting(ItemUsageStat::itemName)
                .contains("company-style-guide", "shop-deploy");
        assertThat(bob).filteredOn(stat -> stat.itemId().equals(TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT))
                .singleElement()
                .satisfies(stat -> assertThat(stat.eventCount()).isEqualTo(2));
    }

    @Test
    void totalStats_countsCorrectly() {
        TotalStats stats = analyticsService.getTotalStats(TestSeeds.TENANT_PAPPLIC);

        // The shared container accumulates rows created by other test classes,
        // so the seed matrix is a lower bound: 9 items / 9 versions / 3 users /
        // 1 opted-in subscription (bob's opt-out does not count).
        assertThat(stats.totalItems()).isGreaterThanOrEqualTo(9);
        assertThat(stats.totalVersions()).isGreaterThanOrEqualTo(9);
        assertThat(stats.totalUsers()).isGreaterThanOrEqualTo(3);
        assertThat(stats.activeSubscriptions()).isGreaterThanOrEqualTo(1);
        // 11 fixture events were just written.
        assertThat(stats.totalEvents()).isGreaterThanOrEqualTo(11);

        // The REST projection reports the same numbers.
        client.get().uri("/api/v1/analytics/stats")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody(TotalStats.class)
                .value(body -> {
                    assertThat(body.totalItems()).isEqualTo(stats.totalItems());
                    assertThat(body.totalUsers()).isEqualTo(stats.totalUsers());
                    assertThat(body.totalEvents()).isGreaterThanOrEqualTo(stats.totalEvents());
                });
    }

    @Test
    void analyticsEndpoints_adminOnly_or_scoped() {
        // Carol holds no role binding at all (not even VIEWER on a project) yet the
        // read-only dashboard is open to her — the protection is scoping, not RBAC:
        // /user-activity is pinned to the authenticated principal and ignores any
        // client-supplied userId, so she can never read bob's activity.
        client.get().uri("/api/v1/analytics/user-activity?limit=10&userId=" + TestSeeds.USER_BOB)
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(1)
                .jsonPath("$[0].itemName").isEqualTo("carol-snippet")
                .jsonPath("$[0].eventCount").isEqualTo(1);

        // Bob, on the same route, sees his own items instead.
        List<ItemUsageStat> bobBody = client.get().uri("/api/v1/analytics/user-activity?limit=10")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBodyList(ItemUsageStat.class)
                .returnResult()
                .getResponseBody();
        assertThat(bobBody).isNotNull();
        assertThat(bobBody).extracting(ItemUsageStat::itemName).doesNotContain("carol-snippet");
        assertThat(bobBody).extracting(ItemUsageStat::itemName).contains("company-style-guide");

        // Tenant-wide aggregates stay readable for a non-admin, but only within
        // her own tenant (enforced by RLS, above).
        client.get().uri("/api/v1/analytics/top-items?from=2020-01-01&to=2020-01-03")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(4);
    }

    // ---------------------------------------------------------------- helpers

    /** Writes {@code count} usage rows dated at noon UTC on {@code day}. */
    private void recordEvents(UUID userId, UUID itemId, UUID versionId, LocalDate day, int count) {
        Instant at = day.atStartOfDay(ZoneOffset.UTC).plusHours(12).toInstant();
        transactionTemplate.execute(status -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            for (int i = 0; i < count; i++) {
                entityManager.createNativeQuery("""
                                INSERT INTO tpr_usage (tenant_id, user_id, item_id, version_id, action, created_at)
                                VALUES (:tenantId, :userId, :itemId, :versionId, 'LOAD', :at)
                                """)
                        .setParameter("tenantId", TestSeeds.TENANT_PAPPLIC)
                        .setParameter("userId", userId)
                        .setParameter("itemId", itemId)
                        .setParameter("versionId", versionId)
                        .setParameter("at", at)
                        .executeUpdate();
            }
            return null;
        });
    }
}
