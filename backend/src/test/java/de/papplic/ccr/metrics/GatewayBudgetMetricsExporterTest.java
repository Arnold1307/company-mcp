package de.papplic.ccr.metrics;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GatewayBudgetMetricsExporterTest {

    @Test
    void deduplicatesConfiguredTenantIdsAndRetainsLastSuccessfulSampleOnRepositoryFailure() {
        UUID tenantId = UUID.randomUUID();
        GatewayBudgetMetricsRepository repository = mock(GatewayBudgetMetricsRepository.class);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        GatewayBudgetMetricsExporter exporter = new GatewayBudgetMetricsExporter(repository, registry,
                tenantId + ", " + tenantId);
        when(repository.maximumUsageRatio(anyList(), anyString()))
                .thenReturn(new BigDecimal("0.75"))
                .thenThrow(new IllegalStateException("database unavailable"));

        exporter.refresh();
        exporter.refresh();

        assertThat(registry.get("gateway_budget_usage_ratio_max").gauge().value()).isEqualTo(0.75d);
        verify(repository, times(2)).maximumUsageRatio(List.of(tenantId), java.time.YearMonth.now(java.time.ZoneOffset.UTC).toString());
    }

    @Test
    void rejectsEnabledExporterWithoutConfiguredTenants() {
        assertThatThrownBy(() -> new GatewayBudgetMetricsExporter(
                mock(GatewayBudgetMetricsRepository.class), new SimpleMeterRegistry(), " , "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("At least one gateway budget metrics tenant");
    }
}
