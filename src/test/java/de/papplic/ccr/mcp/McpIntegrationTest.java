package de.papplic.ccr.mcp;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class McpIntegrationTest extends BaseIntegrationTest {

    @Autowired McpToolProvider toolProvider;
    @Autowired McpAuthService authService;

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
        // experimental-linter is OPTIONAL and alice hasn't opted in → not in effective set
        org.junit.jupiter.api.Assertions.assertThrows(
                java.util.NoSuchElementException.class,
                () -> toolProvider.loadSkill(
                        principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP,
                        "experimental-linter"));
    }
}
