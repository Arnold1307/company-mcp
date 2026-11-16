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

import java.time.LocalDate;
import java.util.List;

/**
 * Dashboard analytics over the telemetry table (Stage 2, Task 11).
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

    @Operation(summary = "Top items by usage", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/top-items")
    public List<ItemUsageStat> topItems(
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal TprPrincipal principal) {
        return analyticsService.getTopItems(principal.tenantId(), limit, from, to);
    }

    @Operation(summary = "Daily activity time series", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/daily-activity")
    public List<DailyActivity> dailyActivity(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal TprPrincipal principal) {
        return analyticsService.getDailyActivity(principal.tenantId(), from, to);
    }

    @Operation(summary = "Current user's activity", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/user-activity")
    public List<ItemUsageStat> userActivity(
            @RequestParam(defaultValue = "10") int limit,
            @AuthenticationPrincipal TprPrincipal principal) {
        return analyticsService.getUserActivity(principal.tenantId(), principal.userId(), limit);
    }

    @Operation(summary = "Tenant-wide aggregate stats", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/stats")
    public TotalStats stats(@AuthenticationPrincipal TprPrincipal principal) {
        return analyticsService.getTotalStats(principal.tenantId());
    }

    @Operation(summary = "Cost per ticket or agent run", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/kosten")
    public List<RunCost> kosten(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal TprPrincipal principal) {
        rbacAuthorizer.requireAdmin(principal.tenantId(), principal);
        return runCostService.list(principal.tenantId(), from, to);
    }

    @Operation(summary = "Run ledger: single runs with skill, model and cost (ADMIN)",
            responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/laeufe")
    public List<RunLedgerEntry> laeufe(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal TprPrincipal principal) {
        rbacAuthorizer.requireAdmin(principal.tenantId(), principal);
        return runCostService.ledger(principal.tenantId(), from, to);
    }

    /** {@code POST /api/v1/analytics/kosten} mit {@code laufRef} und {@code costEur}. */
    @Operation(summary = "Report cost for a ticket or agent run", responses = @ApiResponse(responseCode = "200"))
    @PostMapping("/kosten")
    public ResponseEntity<?> kostenMelden(
            @RequestHeader(value = ServiceTokenGuard.HEADER, required = false) String serviceToken,
            @RequestBody(required = false) RunCostRequest request) {
        if (!serviceTokenGuard.allowsTenant(serviceToken, request == null ? null : request.tenantId())) {
            return serviceTokenGuard.unauthorized();
        }
        RunCostRequest body = request == null
                ? new RunCostRequest(null, null, null, null, null, null)
                : request;
        if (body.tenantId() == null) {
            throw new IllegalArgumentException("tenantId is required");
        }
        return ResponseEntity.ok(runCostService.record(
                body.tenantId(), CatalogSyncService.SYSTEM_USER_ID, body.laufRef(), body.costEur(),
                body.skillHash(), body.modelId(), body.dataClassification()));
    }
}
