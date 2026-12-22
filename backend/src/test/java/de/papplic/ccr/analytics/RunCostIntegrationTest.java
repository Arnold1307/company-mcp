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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Kostenmeldung nur mit Dienst-Token (Schreiben), Kostensicht nur für ADMIN (Lesen).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RunCostIntegrationTest extends BaseIntegrationTest {

    // Shared with application-test.yml (company-mcp.service-token)
    private static final String SERVICE_TOKEN = "test-service-token";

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
                    var testRows = rows.stream()
                            .filter(r -> r.laufRef() != null && r.laufRef().startsWith("test-cost-"))
                            .toList();
                    assertThat(testRows).extracting(RunCost::laufRef)
                            .containsExactly("test-cost-TICKET-1", "test-cost-agent-9");
                    assertThat(testRows.get(0).costEur()).isEqualByComparingTo("1.7500");
                    assertThat(testRows.get(0).eventCount()).isEqualTo(2);
                    assertThat(testRows.get(1).costEur()).isEqualByComparingTo("0.1000");
                    assertThat(testRows.get(1).eventCount()).isEqualTo(1);
                });
    }

    @Test
    void negative_kosten_werden_nicht_gespeichert() {
        client.post().uri("/api/v1/analytics/kosten")
                .header(de.papplic.ccr.portal.ServiceTokenGuard.HEADER, SERVICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"tenantId\":\"" + TestSeeds.TENANT_PAPPLIC + "\",\"laufRef\":\"test-cost-bad\",\"costEur\":-1}")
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
    void melden_ohne_dienst_token_liefert_401_auch_mit_admin_pat() {
        client.post().uri("/api/v1/analytics/kosten")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"tenantId\":\"" + TestSeeds.TENANT_PAPPLIC + "\",\"laufRef\":\"test-cost-x\",\"costEur\":1}")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void kosten_lesen_ohne_anmeldung_liefert_401() {
        client.get().uri("/api/v1/analytics/kosten").exchange().expectStatus().isUnauthorized();
    }

    @Test
    void kosten_lesen_nur_fuer_admin() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        client.get().uri("/api/v1/analytics/kosten?from={from}&to={to}", today, today)
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isForbidden();
    }

    private static final String HASH = "a".repeat(64);

    @Test
    void lauf_mit_freigegebenem_modell_erscheint_im_protokoll() {
        client.post().uri("/api/v1/analytics/kosten")
                .header(de.papplic.ccr.portal.ServiceTokenGuard.HEADER, SERVICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"tenantId\":\"" + TestSeeds.TENANT_PAPPLIC + "\",\"laufRef\":\"test-cost-lineage-1\","
                        + "\"costEur\":0.42,\"skillHash\":\"" + HASH + "\","
                        + "\"modelId\":\"ollama/llama3\",\"dataClassification\":\"RESTRICTED\"}")
                .exchange()
                .expectStatus().isOk();

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        client.get().uri("/api/v1/analytics/laeufe?from={from}&to={to}", today, today)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBodyList(RunLedgerEntry.class)
                .value(rows -> assertThat(rows)
                        .filteredOn(r -> "test-cost-lineage-1".equals(r.laufRef()))
                        .singleElement()
                        .satisfies(r -> {
                            assertThat(r.skillHash()).isEqualTo(HASH);
                            assertThat(r.modelId()).isEqualTo("ollama/llama3");
                            assertThat(r.dataClassification()).isEqualTo("RESTRICTED");
                            assertThat(r.costEur()).isEqualByComparingTo("0.4200");
                        }));
    }

    @Test
    void nicht_freigegebenes_modell_fuer_die_datenklasse_wird_abgelehnt() {
        // gpt-4o ist nur für INTERNAL freigegeben, nicht für CONFIDENTIAL.
        melden(TestSeeds.TENANT_PAPPLIC, "test-cost-lineage-denied", "0.10", HASH, "gpt-4o", "CONFIDENTIAL")
                .expectStatus().isBadRequest();
    }

    @Test
    void modell_ohne_datenklasse_und_ungueltiger_hash_werden_abgelehnt() {
        melden(TestSeeds.TENANT_PAPPLIC, "test-cost-lineage-noclass", "0.10", null, "gpt-4o", null)
                .expectStatus().isBadRequest();
        melden(TestSeeds.TENANT_PAPPLIC, "test-cost-lineage-badhash", "0.10", "not-a-hash", null, null)
                .expectStatus().isBadRequest();
    }

    @Test
    void laufprotokoll_nur_fuer_admin() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        client.get().uri("/api/v1/analytics/laeufe?from={from}&to={to}", today, today)
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isForbidden();
    }

    private org.springframework.test.web.reactive.server.WebTestClient.ResponseSpec melden(
            UUID tenant, String laufRef, String costEur, String skillHash, String modelId, String dataClassification) {
        String json = "{\"tenantId\":\"" + tenant + "\",\"laufRef\":\"" + laufRef + "\",\"costEur\":" + costEur
                + (skillHash == null ? "" : ",\"skillHash\":\"" + skillHash + "\"")
                + (modelId == null ? "" : ",\"modelId\":\"" + modelId + "\"")
                + (dataClassification == null ? "" : ",\"dataClassification\":\"" + dataClassification + "\"")
                + "}";
        return client.post().uri("/api/v1/analytics/kosten")
                .header(de.papplic.ccr.portal.ServiceTokenGuard.HEADER, SERVICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(json)
                .exchange();
    }

    private void melden(String laufRef, String costEur) {
        client.post().uri("/api/v1/analytics/kosten")
                .header(de.papplic.ccr.portal.ServiceTokenGuard.HEADER, SERVICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"tenantId\":\"" + TestSeeds.TENANT_PAPPLIC + "\",\"laufRef\":\""
                        + laufRef + "\",\"costEur\":" + costEur + "}")
                .exchange()
                .expectStatus().isOk();
    }
}
