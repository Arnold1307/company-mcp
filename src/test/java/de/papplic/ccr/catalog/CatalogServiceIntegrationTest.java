package de.papplic.ccr.catalog;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.iam.ScopeType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional
class CatalogServiceIntegrationTest extends BaseIntegrationTest {

    @Autowired ItemService itemService;
    @Autowired VersionService versionService;
    @Autowired SubscriptionService subscriptionService;

    @Test
    void listItems_forTenant() {
        List<TprItem> items = itemService.findAll(TestSeeds.TENANT_PAPPLIC);
        assertThat(items).hasSize(9);
    }

    @Test
    void listItems_filterByType() {
        List<TprItem> tools = itemService.findByType(TestSeeds.TENANT_PAPPLIC, ItemType.TOOL);
        assertThat(tools).allMatch(i -> i.getType() == ItemType.TOOL);
    }

    @Test
    void createItem_andVersion() {
        TprItem item = itemService.create(
                TestSeeds.TENANT_PAPPLIC, "test-item", "Test Item", "A test item",
                ItemType.TOOL, ScopeType.TENANT, TestSeeds.TENANT_PAPPLIC,
                Enforcement.STANDARD, TestSeeds.USER_ALICE);
        assertThat(item.getId()).isNotNull();
        assertThat(item.getName()).isEqualTo("test-item");

        var version = versionService.create(
                TestSeeds.TENANT_PAPPLIC, item.getId(), "1.0.0",
                ContentType.TOOL_DEFINITION, "{\"name\":\"test\"}");
        assertThat(version.getLifecycle()).isEqualTo(Lifecycle.DRAFT);

        versionService.publish(TestSeeds.TENANT_PAPPLIC, version.getId());
        var published = versionService.findById(TestSeeds.TENANT_PAPPLIC, version.getId());
        assertThat(published.getLifecycle()).isEqualTo(Lifecycle.PUBLISHED);
    }

    @Test
    void versionLifecycle_publish_deprecate_archive() {
        // Use an existing item and create a new version
        var version = versionService.create(
                TestSeeds.TENANT_PAPPLIC, TestSeeds.ITEM_SECURITY_SCANNER, "2.0.0",
                ContentType.TOOL_DEFINITION, "{\"name\":\"security-scanner-v2\"}");

        // DRAFT → PUBLISHED
        versionService.publish(TestSeeds.TENANT_PAPPLIC, version.getId());
        assertThat(versionService.findById(TestSeeds.TENANT_PAPPLIC, version.getId()).getLifecycle())
                .isEqualTo(Lifecycle.PUBLISHED);

        // PUBLISHED → DEPRECATED
        versionService.deprecate(TestSeeds.TENANT_PAPPLIC, version.getId());
        assertThat(versionService.findById(TestSeeds.TENANT_PAPPLIC, version.getId()).getLifecycle())
                .isEqualTo(Lifecycle.DEPRECATED);

        // DEPRECATED → ARCHIVED
        versionService.archive(TestSeeds.TENANT_PAPPLIC, version.getId());
        assertThat(versionService.findById(TestSeeds.TENANT_PAPPLIC, version.getId()).getLifecycle())
                .isEqualTo(Lifecycle.ARCHIVED);
    }

    @Test
    void subscription_optInOptOut() {
        // alice has no subscription for experimental-linter — OPTIONAL, so excluded
        var sub = subscriptionService.setSubscription(
                TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_ALICE,
                TestSeeds.ITEM_EXPERIMENTAL_LINTER_TENANT, true);
        assertThat(sub.isOptedIn()).isTrue();

        // Remove subscription
        subscriptionService.removeSubscription(
                TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_ALICE,
                TestSeeds.ITEM_EXPERIMENTAL_LINTER_TENANT);
        var removed = subscriptionService.findByUserAndItem(
                TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_ALICE,
                TestSeeds.ITEM_EXPERIMENTAL_LINTER_TENANT);
        assertThat(removed).isEmpty();
    }

    @Test
    void deleteItem_rejectsWhenEnforcementIsPflicht() {
        assertThatThrownBy(() -> itemService.delete(TestSeeds.TENANT_PAPPLIC, TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void deleteItem_rejectsWhenActiveSubscriptionsExist() {
        // carol is opted-in (active subscription) to experimental-linter TENANT (OPTIONAL)
        assertThatThrownBy(() -> itemService.delete(TestSeeds.TENANT_PAPPLIC, TestSeeds.ITEM_EXPERIMENTAL_LINTER_TENANT))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void deleteItem_succeedsWhenNoBlockingConditions() {
        TprItem item = itemService.create(
                TestSeeds.TENANT_PAPPLIC, "deletable-item", "Deletable Item", "Safe to delete",
                ItemType.RESOURCE, ScopeType.TENANT, TestSeeds.TENANT_PAPPLIC,
                Enforcement.STANDARD, TestSeeds.USER_ALICE);

        itemService.delete(TestSeeds.TENANT_PAPPLIC, item.getId());

        assertThatThrownBy(() -> itemService.findById(TestSeeds.TENANT_PAPPLIC, item.getId()));
    }
}
