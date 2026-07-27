package de.papplic.ccr.mcp;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.catalog.TprItemRepository;
import de.papplic.ccr.telemetry.TprUsageRepository;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class McpIntegrationTest extends BaseIntegrationTest {

    @Autowired McpToolProvider toolProvider;
    @Autowired McpAuthService authService;
    @Autowired WebTestClient webTestClient;
    @Autowired TprUsageRepository usageRepository;
    @Autowired TprItemRepository itemRepository;

    @Test
    void mcpAuthService_validToken() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);
        assertThat(principal).isNotNull();
        assertThat(principal.username()).isEqualTo("alice");
    }

    @Test
    void skillSearch_returnsResults() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);
        var results = toolProvider.skillSearch(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP,
                "style", null);
        assertThat(results).isNotEmpty();
        assertThat(results.stream().anyMatch(r -> r.get("name").equals("company-style-guide"))).isTrue();
    }

    @Test
    void skillSearch_filterByType() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);
        var results = toolProvider.skillSearch(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP,
                "", "TOOL");
        assertThat(results).allMatch(r -> r.get("type").equals("TOOL"));
    }

    @Test
    void loadSkill_returnsContent() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);
        var result = toolProvider.loadSkill(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP,
                "company-style-guide");
        assertThat(result).containsKey("content");
        assertThat(result.get("name")).isEqualTo("company-style-guide");
    }

    @Test
    void loadSkill_notInEffectiveSet_throws() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);
        // A completely unknown skill name must throw NoSuchElementException
        org.junit.jupiter.api.Assertions.assertThrows(
                java.util.NoSuchElementException.class,
                () -> toolProvider.loadSkill(
                        principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP,
                        "nonexistent-skill"));
    }

    @Test
    void transportPath_skillSearch_viaHttp() {
        String mcpPayload = """
                {
                  "jsonrpc": "2.0",
                  "id": 1,
                  "method": "tools/call",
                  "params": {
                    "name": "skill_search",
                    "arguments": {"query": "style"}
                  }
                }""";

        webTestClient.post()
                .uri("/mcp/t/papplic/p/demo-shop")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .bodyValue(mcpPayload)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.result.content").isArray();
    }

    @Test
    void transportPath_loadSkill_viaHttp() {
        String mcpPayload = """
                {
                  "jsonrpc": "2.0",
                  "id": 1,
                  "method": "tools/call",
                  "params": {
                    "name": "load_skill",
                    "arguments": {"name": "company-style-guide"}
                  }
                }""";

        webTestClient.post()
                .uri("/mcp/t/papplic/p/demo-shop")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .bodyValue(mcpPayload)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.result.content").value(content -> assertThat(content).asString().isNotBlank());
    }

    @Test
    void telemetry_recordsSearchEvent() {
        long beforeCount = usageRepository.count();

        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);
        toolProvider.skillSearch(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP,
                "style", null);

        // Wait for async telemetry to persist
        Awaitility.await()
                .atMost(Duration.ofSeconds(2))
                .pollInterval(Duration.ofMillis(50))
                .untilAsserted(() -> {
                    long afterCount = usageRepository.count();
                    assertThat(afterCount).isGreaterThan(beforeCount);
                });

        var usage = usageRepository.findAll().stream()
                .filter(u -> u.getTenantId().equals(TestSeeds.TENANT_PAPPLIC))
                .filter(u -> u.getAction().name().equals("SEARCH"))
                .findFirst();
        assertThat(usage).isPresent();
    }

    @Test
    void telemetry_recordsLoadEvent() {
        long beforeCount = usageRepository.count();

        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);
        toolProvider.loadSkill(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP,
                "company-style-guide");

        // Wait for async telemetry to persist
        Awaitility.await()
                .atMost(Duration.ofSeconds(2))
                .pollInterval(Duration.ofMillis(50))
                .untilAsserted(() -> {
                    long afterCount = usageRepository.count();
                    assertThat(afterCount).isGreaterThan(beforeCount);
                });

        var usage = usageRepository.findAll().stream()
                .filter(u -> u.getTenantId().equals(TestSeeds.TENANT_PAPPLIC))
                .filter(u -> u.getAction().name().equals("LOAD"))
                .findFirst();
        assertThat(usage).isPresent();
    }

    @Test
    void transportPath_missingAuthHeader_returns401() {
        String mcpPayload = """
                {
                  "jsonrpc": "2.0",
                  "id": 1,
                  "method": "tools/call",
                  "params": {
                    "name": "skill_search",
                    "arguments": {"query": "style"}
                  }
                }""";

        webTestClient.post()
                .uri("/mcp/t/papplic/p/demo-shop")
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .bodyValue(mcpPayload)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void transportPath_invalidToken_returns401() {
        String mcpPayload = """
                {
                  "jsonrpc": "2.0",
                  "id": 1,
                  "method": "tools/call",
                  "params": {
                    "name": "skill_search",
                    "arguments": {"query": "style"}
                  }
                }""";

        webTestClient.post()
                .uri("/mcp/t/papplic/p/demo-shop")
                .header("Authorization", "Bearer ccr_0000000000000000000000000000000000000000")
                .header("Content-Type", "application/json")
                .bodyValue(mcpPayload)
                .exchange()
                .expectStatus().isUnauthorized();
    }
}
