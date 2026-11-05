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
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RunCostIntegrationTest extends BaseIntegrationTest {

    @Autowired WebTestClient client;
    @Autowired TenantContext tenantContext;
    @Autowired TransactionTemplate transactionTemplate;

    @PersistenceContext EntityManager entityManager;

    @BeforeEach
    void kostenDerTestdatenLoeschen() {
        transactionTemplate.execute(status -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            entityManager.createNativeQuery("""
                            DELETE FROM tpr_run_cost
                            WHERE lauf_ref LIKE 'test-cost-%'
                            """)
                    .executeUpdate();
            return null;
        });
    }

    @Test
    void summiert_kosten_je_ticket_oder_agentenlauf() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        melden("test-cost-TICKET-1", "1.50");
        melden("test-cost-TICKET-1", "0.25");
        melden("test-cost-agent-9", "0.10");

        client.get().uri("/api/v1/analytics/kosten?from={from}&to={to}", today, today)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBodyList(RunCost.class)
                .value(rows -> {
                    assertThat(rows).extracting(RunCost::laufRef)
                            .containsExactly("test-cost-TICKET-1", "test-cost-agent-9");
                    assertThat(rows.get(0).costEur()).isEqualByComparingTo("1.7500");
                    assertThat(rows.get(0).eventCount()).isEqualTo(2);
                    assertThat(rows.get(1).costEur()).isEqualByComparingTo("0.1000");
                    assertThat(rows.get(1).eventCount()).isEqualTo(1);
                });
    }

    @Test
    void negative_kosten_werden_nicht_gespeichert() {
        client.post().uri("/api/v1/analytics/kosten")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"laufRef\":\"test-cost-bad\",\"costEur\":-1}")
                .exchange()
                .expectStatus().isBadRequest();

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        client.get().uri("/api/v1/analytics/kosten?from={from}&to={to}", today, today)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBodyList(RunCost.class)
                .value(rows -> assertThat(rows).extracting(RunCost::laufRef).doesNotContain("test-cost-bad"));
    }

    @Test
    void ohne_anmeldung_liefert_401() {
        client.get().uri("/api/v1/analytics/kosten").exchange().expectStatus().isUnauthorized();
        client.post().uri("/api/v1/analytics/kosten")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"laufRef\":\"test-cost-x\",\"costEur\":1}")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    private void melden(String laufRef, String costEur) {
        client.post().uri("/api/v1/analytics/kosten")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"laufRef\":\"" + laufRef + "\",\"costEur\":" + costEur + "}")
                .exchange()
                .expectStatus().isOk();
    }
}
