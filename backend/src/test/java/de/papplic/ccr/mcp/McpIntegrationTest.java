package de.papplic.ccr.mcp;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.catalog.TprItemRepository;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.models.DataClassification;
import de.papplic.ccr.models.ModelRegistryService;
import de.papplic.ccr.resolution.ResolutionCache;
import de.papplic.ccr.telemetry.TprUsageRepository;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class McpIntegrationTest extends BaseIntegrationTest {

    @Autowired McpToolProvider toolProvider;
    @Autowired McpAuthService authService;
    @Autowired WebTestClient webTestClient;
    @Autowired TprUsageRepository usageRepository;
    @Autowired TprItemRepository itemRepository;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired TenantContext tenantContext;
    @Autowired TransactionTemplate transactionTemplate;
    @Autowired ModelRegistryService modelRegistryService;
    @Autowired ResolutionCache resolutionCache;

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
    void allSeedSkillsCarryExplicitClassification() {
        List<String> contents = transactionTemplate.execute(status -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            List<String> all = new java.util.ArrayList<>();
            all.addAll(jdbcTemplate.queryForList(
                    "SELECT content FROM tpr_item_version WHERE id::text LIKE '17171717-%'", String.class));
            all.addAll(jdbcTemplate.queryForList(
                    "SELECT content_markdown FROM skill_version WHERE id::text LIKE '55555555-%'", String.class));
            all.addAll(jdbcTemplate.queryForList(
                    "SELECT content_markdown FROM personal_skill WHERE id::text LIKE '66666666-%'", String.class));
            return all;
        });

        assertThat(contents).hasSize(16);
        assertThat(contents).allSatisfy(c ->
                assertThat(modelRegistryService.extractClassification(c))
                        .contains(DataClassification.INTERNAL));
    }

    @Test
    void loadSkill_withTargetModel_allowsClassifiedSeedSkills() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);

        var promptResult = toolProvider.loadSkill(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP,
                "company-style-guide", "gpt-4o");
        assertThat(promptResult.get("name")).isEqualTo("company-style-guide");

        var toolResult = toolProvider.loadSkill(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP,
                "security-scanner", "gpt-4o");
        assertThat(toolResult.get("name")).isEqualTo("security-scanner");
    }

    @Test
    void loadSkill_withTargetModel_unclassifiedSkillFailsClosedAsRestricted() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);
        UUID itemId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        String skillName = "unclassified-target-model-test-" + itemId.toString().substring(0, 8);
        try {
            transactionTemplate.executeWithoutResult(status -> {
                tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
                jdbcTemplate.update("""
                        INSERT INTO tpr_item (id, tenant_id, name, display_name, description, type, scope_type, scope_id, created_by)
                        VALUES (?, ?, ?, ?, 'Unclassified test', 'RESOURCE', 'TENANT', ?, ?)
                        """, itemId, TestSeeds.TENANT_PAPPLIC, skillName, skillName, TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_ALICE);
                jdbcTemplate.update("""
                        INSERT INTO tpr_item_version (id, tenant_id, item_id, version_number, channel, lifecycle, content_type, content)
                        VALUES (?, ?, ?, '1.0.0', 'STABLE', 'PUBLISHED', 'RESOURCE_TEXT', 'Plain content without classification label.')
                        """, versionId, TestSeeds.TENANT_PAPPLIC, itemId);
            });
            resolutionCache.invalidateTenant(TestSeeds.TENANT_PAPPLIC);

            // gpt-4o is approved up to INTERNAL only -> must reject unlabeled skill (treated as RESTRICTED).
            assertThatThrownBy(() -> toolProvider.loadSkill(
                    principal, TestSeeds.TENANT_PAPPLIC, null, skillName, "gpt-4o"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("violates compliance")
                    .hasMessageContaining("RESTRICTED");

            // ollama/llama3 is approved up to RESTRICTED -> allowed even without label.
            var loaded = toolProvider.loadSkill(
                    principal, TestSeeds.TENANT_PAPPLIC, null, skillName, "ollama/llama3");
            assertThat(loaded.get("name")).isEqualTo(skillName);
            Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
                Long n = transactionTemplate.execute(s -> {
                    tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
                    return jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM tpr_usage WHERE item_id = ?", Long.class, itemId);
                });
                assertThat(n).isGreaterThanOrEqualTo(1L);
            });
        } finally {
            transactionTemplate.executeWithoutResult(status -> {
                tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
                jdbcTemplate.update("DELETE FROM tpr_usage WHERE item_id = ?", itemId);
                jdbcTemplate.update("DELETE FROM tpr_item_version WHERE id = ?", versionId);
                jdbcTemplate.update("DELETE FROM tpr_item WHERE id = ?", itemId);
            });
            resolutionCache.invalidateTenant(TestSeeds.TENANT_PAPPLIC);
        }
    }

    /**
     * Performs the MCP Streamable HTTP session handshake and returns the session ID.
     * The initialize request is handled by the transport framework before any auth check,
     * so authorizationHeader may be null for unauthenticated session creation.
     */
    private String initMcpSession(String authorizationHeader) {
        String initPayload = """
                {"jsonrpc":"2.0","id":0,"method":"initialize","params":{"protocolVersion":"2024-11-05","capabilities":{},"clientInfo":{"name":"test","version":"1.0"}}}""";

        WebTestClient.RequestBodySpec spec = webTestClient.post()
                .uri("/mcp/t/papplic/p/demo-shop")
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream");

        if (authorizationHeader != null) {
            spec = spec.header("Authorization", authorizationHeader);
        }

        String sessionId = spec.bodyValue(initPayload)
                .exchange()
                .expectStatus().isOk()
                .returnResult(byte[].class)
                .getResponseHeaders()
                .getFirst("mcp-session-id");

        assertThat(sessionId).isNotNull().isNotEmpty();
        return sessionId;
    }

    /**
     * Extracts the JSON payload from an MCP SSE response body.
     * The Streamable HTTP transport returns {@code text/event-stream} with lines like
     * {@code data: {...}} — this helper strips the SSE framing to get the raw JSON.
     */
    private static String extractSseJson(String sseBody) {
        return sseBody.lines()
                .filter(l -> l.startsWith("data: "))
                .map(l -> l.substring(6))
                .findFirst()
                .orElseGet(() -> sseBody.trim()); // fall back to raw body if not SSE
    }

    @Test
    void transportPath_skillSearch_viaHttp() {
        String sessionId = initMcpSession("Bearer " + TestSeeds.ALICE_TOKEN);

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
                .header("mcp-session-id", sessionId)
                .bodyValue(mcpPayload)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .value(body -> assertThat(extractSseJson(body)).contains("\"content\""));
    }

    @Test
    void transportPath_loadSkill_viaHttp() {
        String sessionId = initMcpSession("Bearer " + TestSeeds.ALICE_TOKEN);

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
                .header("mcp-session-id", sessionId)
                .bodyValue(mcpPayload)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .value(body -> assertThat(extractSseJson(body)).contains("\"content\""));
    }

    @Test
    void telemetry_recordsSearchEvent() {
        long beforeCount = countUsageEvents();

        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);
        toolProvider.skillSearch(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP,
                "style", null);

        // usageRepository.count() is blocked by FORCE RLS from the test thread (no tenant context);
        // use JdbcTemplate + TenantContext inside a TransactionTemplate to bypass this.
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> assertThat(countUsageEvents()).isGreaterThan(beforeCount));

        assertThat(countUsageEventsOfAction("SEARCH")).isGreaterThan(0);
    }

    @Test
    void telemetry_recordsLoadEvent() {
        long beforeCount = countUsageEvents();

        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);
        toolProvider.loadSkill(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP,
                "company-style-guide");

        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> assertThat(countUsageEvents()).isGreaterThan(beforeCount));

        assertThat(countUsageEventsOfAction("LOAD")).isGreaterThan(0);
    }

    private long countUsageEvents() {
        Long count = transactionTemplate.execute(status -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            return jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM tpr_usage WHERE tenant_id = ?",
                    Long.class, TestSeeds.TENANT_PAPPLIC);
        });
        return count != null ? count : 0L;
    }

    private long countUsageEventsOfAction(String action) {
        Long count = transactionTemplate.execute(status -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            return jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM tpr_usage WHERE tenant_id = ? AND action = ?",
                    Long.class, TestSeeds.TENANT_PAPPLIC, action);
        });
        return count != null ? count : 0L;
    }

    @Test
    void transportPath_missingAuth_toolCallReturnsError() {
        // /mcp/** is permitAll(); auth is enforced inside McpToolProvider, not at HTTP level.
        // Unauthenticated tool calls return HTTP 200 with isError:true in the MCP result.
        String sessionId = initMcpSession(null);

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
                .header("mcp-session-id", sessionId)
                .bodyValue(mcpPayload)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .value(body -> assertThat(extractSseJson(body)).contains("isError"));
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
