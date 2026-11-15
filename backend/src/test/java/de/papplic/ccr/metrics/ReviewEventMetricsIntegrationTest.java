package de.papplic.ccr.metrics;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.gateway.ChatCompletionsController;
import de.papplic.ccr.gateway.BudgetGuard;
import de.papplic.ccr.portal.ServiceTokenGuard;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReviewEventMetricsIntegrationTest extends BaseIntegrationTest {

    private static final String EVENTS = "/api/v1/events";

    @Autowired WebTestClient webTestClient;
    @Autowired ReviewEventMetricsExporter exporter;
    @Autowired GatewayBudgetMetricsExporter gatewayBudgetExporter;
    @Autowired BudgetGuard budgetGuard;
    @Autowired EntityManager entityManager;
    @Autowired TransactionTemplate transactionTemplate;

    @Test
    void exporterCountsOnlyPruefstandLifecycleEventsForConfiguredTenantAndExposesPrometheusSeries() {
        post(TestSeeds.TENANT_PAPPLIC, "review.started", "pruefstand", Instant.now().minusSeconds(120).toString());
        post(TestSeeds.TENANT_PAPPLIC, "review.completed", "pruefstand", Instant.now().minusSeconds(90).toString());
        post(TestSeeds.TENANT_PAPPLIC, "review.failed", "pruefstand", Instant.now().minusSeconds(60).toString());
        post(TestSeeds.TENANT_PAPPLIC, "review.completed", "another-system", Instant.now().minusSeconds(30).toString());
        UUID otherTenant = createTenant();
        post(otherTenant, "review.failed", "pruefstand", Instant.now().toString());

        exporter.refresh();

        webTestClient.get().uri("/actuator/prometheus").exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .consumeWith(result -> {
                    String body = result.getResponseBody();
                    assertThat(body).contains("pruefstand_review_started_events_28d{service=\"company-mcp\"} 1.0");
                    assertThat(body).contains("pruefstand_review_completed_events_28d{service=\"company-mcp\"} 1.0");
                    assertThat(body).contains("pruefstand_review_failed_events_28d{service=\"company-mcp\"} 1.0");
                    assertThat(body).doesNotContain("tenant=").doesNotContain("project=");
                });
    }

    @Test
    void budgetExporterPublishesTheMaximumConfiguredTenantRatioWithoutTenantLabels() {
        budgetGuard.upsert(TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP,
                BudgetGuard.currentYearMonth(), new BigDecimal("10.0000"), new BigDecimal("7.0000"));
        budgetGuard.upsert(TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_BACKEND_API,
                BudgetGuard.currentYearMonth(), new BigDecimal("20.0000"), new BigDecimal("19.0000"));

        gatewayBudgetExporter.refresh();

        webTestClient.get().uri("/actuator/prometheus").exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .consumeWith(result -> {
                    String body = result.getResponseBody();
                    assertThat(body).contains("gateway_budget_usage_ratio_max{service=\"company-mcp\"} 0.95");
                    assertThat(body).doesNotContain("tenant=").doesNotContain("project=");
                });
    }

    private void post(UUID tenantId, String eventType, String source, String occurredAt) {
        String id = UUID.randomUUID().toString();
        String body = """
                {"event_id":"%s","event_type":"%s","occurred_at":"%s",
                 "trace_id":"%s","source":{"system":"%s","instance":"test"},
                 "payload":{"run_id":"%s"}}
                """.formatted(id, eventType, occurredAt, UUID.randomUUID().toString().replace("-", ""), source, id);
        webTestClient.post().uri(EVENTS).contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, tenantId.toString())
                .bodyValue(body).exchange().expectStatus().isCreated();
    }

    private UUID createTenant() {
        UUID id = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> entityManager.createNativeQuery(
                        "INSERT INTO tenant (id, slug, name) VALUES (:id, :slug, 'Metrics test tenant')")
                .setParameter("id", id)
                .setParameter("slug", "metrics-" + id.toString().substring(0, 8))
                .executeUpdate());
        return id;
    }
}
