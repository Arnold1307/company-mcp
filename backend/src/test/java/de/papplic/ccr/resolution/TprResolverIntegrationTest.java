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
    void aliceWithDemoShop() {
        List<ResolvedItem> result = resolver.resolve(
                TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_ALICE, TestSeeds.PROJECT_DEMO_SHOP);
        Set<String> names = result.stream().map(ResolvedItem::name).collect(Collectors.toSet());

        // company-style-guide (PFLICHT, TENANT)
        assertThat(names).contains("company-style-guide");
        assertThat(findByName(result, "company-style-guide").scopeType().name()).isEqualTo("TENANT");

        // security-scanner (STANDARD, no opt-out from alice)
        assertThat(names).contains("security-scanner");

        // code-formatter (PROJECT version wins over TENANT by precedence)
        assertThat(names).contains("code-formatter");
        assertThat(findByName(result, "code-formatter").scopeType().name()).isEqualTo("PROJECT");

        // shop-deploy (PROJECT STANDARD)
        assertThat(names).contains("shop-deploy");

        // experimental-linter: OPTIONAL, alice has no opt-in → excluded
        assertThat(names).doesNotContain("experimental-linter");

        assertThat(result).hasSize(4);
    }

    @Test
    void bobWithDemoShop() {
        List<ResolvedItem> result = resolver.resolve(
                TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_BOB, TestSeeds.PROJECT_DEMO_SHOP);
        Set<String> names = result.stream().map(ResolvedItem::name).collect(Collectors.toSet());

        // company-style-guide: PFLICHT wins over bob's USER override
        assertThat(names).contains("company-style-guide");
        assertThat(findByName(result, "company-style-guide").scopeType().name()).isEqualTo("TENANT");

        // security-scanner: bob opted out
        assertThat(names).doesNotContain("security-scanner");

        // code-formatter: PROJECT version, precedence
        assertThat(names).contains("code-formatter");
        assertThat(findByName(result, "code-formatter").scopeType().name()).isEqualTo("PROJECT");

        // shop-deploy: PROJECT STANDARD
        assertThat(names).contains("shop-deploy");

        // experimental-linter: OPTIONAL, no opt-in from bob
        assertThat(names).doesNotContain("experimental-linter");

        assertThat(result).hasSize(3);
    }

    @Test
    void carolWithNoProject() {
        List<ResolvedItem> result = resolver.resolve(
                TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_CAROL, null);
        Set<String> names = result.stream().map(ResolvedItem::name).collect(Collectors.toSet());

        // company-style-guide (PFLICHT)
        assertThat(names).contains("company-style-guide");
        // security-scanner (STANDARD, no opt-out)
        assertThat(names).contains("security-scanner");
        // code-formatter (TENANT version, no project context)
        assertThat(names).contains("code-formatter");
        assertThat(findByName(result, "code-formatter").scopeType().name()).isEqualTo("TENANT");
        // experimental-linter (OPTIONAL, carol opted in to TENANT-scope item)
        assertThat(names).contains("experimental-linter");
        // carol-snippet (USER item)
        assertThat(names).contains("carol-snippet");
        // shop-deploy: no project context → excluded
        assertThat(names).doesNotContain("shop-deploy");

        assertThat(result).hasSize(5);
    }

    @Test
    void carolWithDemoShop() {
        List<ResolvedItem> result = resolver.resolve(
                TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_CAROL, TestSeeds.PROJECT_DEMO_SHOP);
        Set<String> names = result.stream().map(ResolvedItem::name).collect(Collectors.toSet());

        assertThat(names).contains("company-style-guide");
        assertThat(names).contains("security-scanner");
        // code-formatter: PROJECT version wins
        assertThat(names).contains("code-formatter");
        assertThat(findByName(result, "code-formatter").scopeType().name()).isEqualTo("PROJECT");
        // experimental-linter: carol opted in to TENANT item; PROJECT item also OPTIONAL
        // The resolver should include the winning item (carol's subscription is on the TENANT item,
        // but PROJECT > TENANT precedence — the PROJECT item wins, and carol has no subscription for it.
        // OPTIONAL with no subscription = excluded. But carol DID opt in to the TENANT-scope one.
        // With precedence: PROJECT > TENANT, the PROJECT version wins. Carol has no subscription
        // for the PROJECT item → OPTIONAL → excluded.
        // HOWEVER: the spec says carol+demo-shop should include experimental-linter.
        // This means the subscription on the TENANT item should carry over (the user opted in to
        // the concept of "experimental-linter", regardless of which scope wins).
        // Resolver approach: subscription is matched by item_id. The winning item (PROJECT scope)
        // has a different item_id than the TENANT item. So carol's subscription doesn't apply.
        // But the spec expects it to be included. Resolution: subscriptions should match by NAME
        // across scopes, or the TENANT opt-in should propagate. Check spec carefully.
        //
        // Looking at the spec's subscription table: carol opted in to ITEM_EXPERIMENTAL_LINTER_TENANT.
        // The winning item for "experimental-linter" with project context is the PROJECT-scope item
        // (different item_id). Carol has no subscription for that item_id.
        // But the spec says carol+demo-shop includes experimental-linter.
        //
        // Interpretation: subscription opt-in applies to the NAME, not the specific item_id.
        // The resolver should check: does the user have ANY subscription with opted_in=true
        // for any item with this name?
        assertThat(names).contains("experimental-linter");
        // carol-snippet (USER item)
        assertThat(names).contains("carol-snippet");
        // shop-deploy (PROJECT STANDARD)
        assertThat(names).contains("shop-deploy");

        assertThat(result).hasSize(6);
    }

    private ResolvedItem findByName(List<ResolvedItem> items, String name) {
        return items.stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
    }
}
