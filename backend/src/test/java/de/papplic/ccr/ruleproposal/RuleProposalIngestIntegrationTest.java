package de.papplic.ccr.ruleproposal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.portal.ServiceTokenGuard;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the Prüfstand -> company-mcp rule-proposal intake contract (POST /api/v1/rule-proposals).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RuleProposalIngestIntegrationTest extends BaseIntegrationTest {

    private static final String ENDPOINT = "/api/v1/rule-proposals";

    @Autowired
    WebTestClient webTestClient;

    @Test
    void ingestsPruefstandProposalPayloadIdempotentlyWithServiceToken() {
        String body = """
                {
                  "schema_version": 1,
                  "sourceSystem": "pruefstand",
                  "proposals": [
                    {
                      "proposal_version": 1,
                      "status": "draft",
                      "requires_human_approval": true,
                      "target": "company-mcp",
                      "rule_id": "SEC-LOG-TOKEN-IT",
                      "title": "Review recurring finding pattern: Token in log",
                      "summary": "Finding rule SEC-LOG-TOKEN-IT recurred across 3 projects.",
                      "occurrence_count": 3,
                      "distinct_project_count": 3,
                      "examples": [
                        {
                          "project": "demo-a",
                          "commit_sha": "0123456789abcdef",
                          "finding_id": "f-1",
                          "title": "Token in log",
                          "category": "security",
                          "severity": "high"
                        }
                      ]
                    }
                  ]
                }
                """;

        byte[] firstBody = webTestClient.post().uri(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header("X-Tenant-Id", TestSeeds.TENANT_PAPPLIC.toString())
                .bodyValue(body)
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$[0].sourceSystem").isEqualTo("pruefstand")
                .jsonPath("$[0].sourceId").isEqualTo("SEC-LOG-TOKEN-IT")
                .jsonPath("$[0].state").isEqualTo("OPEN")
                .jsonPath("$[0].suggestedSlug").isEqualTo("rule-sec-log-token-it")
                .jsonPath("$[0].version").isEqualTo(0)
                .returnResult()
                .getResponseBody();

        String firstId = new String(firstBody, java.nio.charset.StandardCharsets.UTF_8)
                .replaceAll(".*\"id\"\\s*:\\s*\"([^\"]+)\".*", "$1");

        // Repeat submission with same sourceSystem + sourceId upserts instead of duplicating.
        webTestClient.post().uri(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header("X-Tenant-Id", TestSeeds.TENANT_PAPPLIC.toString())
                .bodyValue(body)
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(1)
                .jsonPath("$[0].id").isEqualTo(firstId)
                .jsonPath("$[0].sourceId").isEqualTo("SEC-LOG-TOKEN-IT")
                .jsonPath("$[0].version").isEqualTo(1);

        assertThat(firstId).hasSize(36);
    }

    @Test
    void rejectsMissingOrInvalidServiceToken() {
        webTestClient.post().uri(ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"schema_version\":1,\"proposals\":[]}")
                .exchange()
                .expectStatus().isUnauthorized();
    }
}
