package de.papplic.ccr.metrics;

import de.papplic.ccr.gateway.BudgetGuard;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.ZoneOffset;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/** Exports the maximum current-month usage ratio for configured tenants without tenant/project labels. */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "company-mcp.observability.gateway-budget", name = "enabled", havingValue = "true")
public class GatewayBudgetMetricsExporter {

    private final GatewayBudgetMetricsRepository repository;
    private final List<UUID> tenantIds;
    private final AtomicReference<Double> maximumRatio = new AtomicReference<>(Double.NaN);

    public GatewayBudgetMetricsExporter(GatewayBudgetMetricsRepository repository, MeterRegistry registry,
                                        @Value("${company-mcp.observability.gateway-budget.tenant-ids}") String configuredTenantIds) {
        this.repository = repository;
        this.tenantIds = Arrays.stream(configuredTenantIds.split(","))
                .map(String::trim).filter(value -> !value.isEmpty()).map(UUID::fromString).distinct().toList();
        if (tenantIds.isEmpty()) {
            throw new IllegalArgumentException("At least one gateway budget metrics tenant must be configured");
        }
        Gauge.builder("gateway_budget_usage_ratio_max", maximumRatio, value -> value.get())
                .register(registry);
    }

    @Scheduled(fixedDelayString = "${company-mcp.observability.gateway-budget.refresh-interval:60000}", initialDelay = 0)
    public void refresh() {
        try {
            BigDecimal ratio = repository.maximumUsageRatio(tenantIds, YearMonth.now(ZoneOffset.UTC).toString());
            maximumRatio.set(ratio == null ? Double.NaN : ratio.doubleValue());
        } catch (RuntimeException exception) {
            // Keep the last successful sample and avoid logging configured tenant identifiers.
            log.warn("Could not refresh gateway budget metrics; retaining last sample ({})",
                    exception.getClass().getSimpleName());
        }
    }
}
