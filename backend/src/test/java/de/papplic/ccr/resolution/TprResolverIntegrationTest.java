package de.papplic.ccr.resolution;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class TprResolverIntegrationTest extends BaseIntegrationTest {

    @Autowired
    TprResolver resolver;

    @Test
    void aliceWithDemoShop_includesAllScopedItems() {
        List<ResolvedItem> result = resolver.resolve(
                TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_ALICE, TestSeeds.PROJECT_DEMO_SHOP);
        Set<String> names = result.stream().map(ResolvedItem::name).collect(Collectors.toSet());

        // All tenant + project items are included (no opt-in required)
        assertThat(names).contains("company-style-guide");
        assertThat(names).contains("security-scanner");
        assertThat(names).contains("experimental-linter");
        assertThat(names).contains("shop-deploy");

        // code-formatter: PROJECT wins over TENANT by scope precedence
        assertThat(names).contains("code-formatter");
        assertThat(findByName(result, "code-formatter").scopeType().name()).isEqualTo("PROJECT");

        assertThat(result).hasSize(5);
    }

    @Test
    void bobWithDemoShop_includesUserScopeWinnerByPrecedence() {
        List<ResolvedItem> result = resolver.resolve(
                TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_BOB, TestSeeds.PROJECT_DEMO_SHOP);
        Set<String> names = result.stream().map(ResolvedItem::name).collect(Collectors.toSet());

        // security-scanner: bob has a subscription but resolver no longer uses subscriptions
        assertThat(names).contains("security-scanner");

        // company-style-guide: bob has a USER-scope override → USER wins over TENANT
        assertThat(names).contains("company-style-guide");
        assertThat(findByName(result, "company-style-guide").scopeType().name()).isEqualTo("USER");

        // code-formatter: PROJECT wins over TENANT
        assertThat(names).contains("code-formatter");
        assertThat(findByName(result, "code-formatter").scopeType().name()).isEqualTo("PROJECT");

        assertThat(names).contains("experimental-linter");
        assertThat(names).contains("shop-deploy");
        assertThat(result).hasSize(5);
    }

    @Test
    void carolWithNoProject_onlyTenantItems() {
        List<ResolvedItem> result = resolver.resolve(
                TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_CAROL, null);
        Set<String> names = result.stream().map(ResolvedItem::name).collect(Collectors.toSet());

        // carol has carol-snippet USER-scope; TENANT items also included
        assertThat(names).contains("company-style-guide");
        assertThat(names).contains("security-scanner");
        assertThat(names).contains("experimental-linter");
        assertThat(names).contains("carol-snippet");
        // code-formatter: only TENANT version (no project context)
        assertThat(findByName(result, "code-formatter").scopeType().name()).isEqualTo("TENANT");
    }

    private ResolvedItem findByName(List<ResolvedItem> items, String name) {
        return items.stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
    }
}
