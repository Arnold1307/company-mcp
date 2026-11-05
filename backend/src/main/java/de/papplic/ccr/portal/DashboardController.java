package de.papplic.ccr.portal;

import de.papplic.ccr.analytics.AnalyticsService;
import de.papplic.ccr.catalog.CatalogSyncService;
import de.papplic.ccr.config.RBACAuthorizer;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestHeader;
import de.papplic.ccr.analytics.DailyActivity;
import de.papplic.ccr.analytics.ItemUsageStat;
import de.papplic.ccr.analytics.RunCost;
import de.papplic.ccr.analytics.RunCostRequest;
import de.papplic.ccr.analytics.RunCostService;
import de.papplic.ccr.analytics.RunLedgerEntry;
import de.papplic.ccr.analytics.TotalStats;
import de.papplic.ccr.iam.TprPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.time.LocalDate;
import java.util.List;

/**
 * Dashboard analytics over the telemetry table (Stage 2, Task 11).
 *
 * <p>{@code /api/v1/analytics/**} — authentication is enforced by
 * {@code SecurityConfig} for all {@code /api/**} routes. The tenant is always
 * taken from the authenticated principal, never from a request parameter, and
 * {@code /user-activity} is additionally pinned to the caller's own user id, so
 * a non-admin can only ever read their own scope.
 *
 * <p>JPA work is blocking, so each handler is offloaded onto the virtual-thread
 * scheduler exactly like the other reactive controllers in this package.
 */
@Tag(name = "Analytics")
@RestController
@RequestMapping("/api/v1/analytics")
@RequiredArgsConstructor
public class DashboardController {

    private final AnalyticsService analyticsService;
    private final RunCostService runCostService;
    private final ServiceTokenGuard serviceTokenGuard;
    private final de.papplic.ccr.config.RBACAuthorizer rbacAuthorizer;
    private final Scheduler virtualScheduler;

    /**
     * {@code GET /api/v1/analytics/top-items?limit=10&from=2026-01-01&to=2026-12-31}
     *
     * <p>{@code from}/{@code to} are optional ISO dates and both inclusive; when
     * omitted the service falls back to the last 30 days.
     */
    @Operation(summary = "Top items by usage", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/top-items")
    public Mono<List<ItemUsageStat>> topItems(
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal TprPrincipal principal) {

        return Mono.fromCallable(() -> analyticsService.getTopItems(principal.tenantId(), limit, from, to))
                .subscribeOn(virtualScheduler);
    }

    /**
     * {@code GET /api/v1/analytics/daily-activity?from=2026-07-01&to=2026-07-31}
     *
     * <p>Sparse series: days without events are not returned.
     */
    @Operation(summary = "Daily activity time series", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/daily-activity")
    public Mono<List<DailyActivity>> dailyActivity(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal TprPrincipal principal) {

        return Mono.fromCallable(() -> analyticsService.getDailyActivity(principal.tenantId(), from, to))
                .subscribeOn(virtualScheduler);
    }

    /**
     * {@code GET /api/v1/analytics/user-activity?limit=10} — always scoped to the
     * authenticated user; there is deliberately no {@code userId} parameter.
     */
    @Operation(summary = "Current user's activity", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/user-activity")
    public Mono<List<ItemUsageStat>> userActivity(
            @RequestParam(defaultValue = "10") int limit,
            @AuthenticationPrincipal TprPrincipal principal) {

        return Mono.fromCallable(
                        () -> analyticsService.getUserActivity(principal.tenantId(), principal.userId(), limit))
                .subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Tenant-wide aggregate stats", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/stats")
    public Mono<TotalStats> stats(@AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> analyticsService.getTotalStats(principal.tenantId()))
                .subscribeOn(virtualScheduler);
    }

    /**
     * {@code GET /api/v1/analytics/kosten?from=2026-01-01&to=2026-01-31}
     *
     * <p>Summiert vom Client gemeldete Kosten je Ticket- oder Lauf-Schlüssel.
     * Der Mandant kommt aus der Anmeldung.
     */
    @Operation(summary = "Cost per ticket or agent run", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/kosten")
    public Mono<List<RunCost>> kosten(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal TprPrincipal principal) {

        return Mono.fromCallable(() -> {
            rbacAuthorizer.requireAdmin(principal.tenantId(), principal);
            return runCostService.list(principal.tenantId(), from, to);
        }).subscribeOn(virtualScheduler);
    }

    /**
     * {@code GET /api/v1/analytics/laeufe?from=...&to=...}: einzelne Läufe mit Skill-Version,
     * Modell und Datenklasse. Nur ADMIN, weil die Liste Nutzungs- und Kostendetails enthält.
     */
    @Operation(summary = "Run ledger: single runs with skill, model and cost (ADMIN)",
            responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/laeufe")
    public Mono<List<RunLedgerEntry>> laeufe(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal TprPrincipal principal) {

        return Mono.fromCallable(() -> {
            rbacAuthorizer.requireAdmin(principal.tenantId(), principal);
            return runCostService.ledger(principal.tenantId(), from, to);
        }).subscribeOn(virtualScheduler);
    }

    /** {@code POST /api/v1/analytics/kosten} mit {@code laufRef} und {@code costEur}. */
    @Operation(summary = "Report cost for a ticket or agent run", responses = @ApiResponse(responseCode = "200"))
    @PostMapping("/kosten")
    public Mono<ResponseEntity<?>> kostenMelden(
            @RequestHeader(value = ServiceTokenGuard.HEADER, required = false) String serviceToken,
            @RequestBody(required = false) RunCostRequest request) {

        // Nur die Agenten-Runtime meldet Kosten, mit dem Dienst-Token. Nutzer-PATs reichen nicht.
        if (!serviceTokenGuard.matches(serviceToken)) {
            return Mono.just(serviceTokenGuard.unauthorized());
        }
        return Mono.<ResponseEntity<?>>fromCallable(() -> {
            RunCostRequest body = request == null
                    ? new RunCostRequest(null, null, null, null, null, null)
                    : request;
            if (body.tenantId() == null) {
                throw new IllegalArgumentException("tenantId is required");
            }
            // Dienst-Meldungen werden dem Systemkonto zugeordnet, wie beim KANON-Sync.
            return ResponseEntity.ok(runCostService.record(
                    body.tenantId(), CatalogSyncService.SYSTEM_USER_ID, body.laufRef(), body.costEur(),
                    body.skillHash(), body.modelId(), body.dataClassification()));
        }).subscribeOn(virtualScheduler);
    }
}
