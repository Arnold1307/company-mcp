package de.adesso.ccr;

import de.adesso.ccr.iam.Tenant;
import de.adesso.ccr.iam.TenantRepository;
import de.adesso.ccr.catalog.TprItem;
import de.adesso.ccr.catalog.TprItemRepository;
import de.adesso.ccr.catalog.TprItemVersion;
import de.adesso.ccr.catalog.TprItemVersionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class RepositoryIntegrationTest extends BaseIntegrationTest {

    @Autowired TenantRepository tenantRepo;
    @Autowired TprItemRepository itemRepo;
    @Autowired TprItemVersionRepository versionRepo;
    @Autowired EntityManager em;

    private void activateTenant() {
        em.createNativeQuery("SELECT set_config('app.current_tenant_id', :id, true)")
          .setParameter("id", TestSeeds.TENANT_ADESSO.toString())
          .getSingleResult();
    }

    @Test
    void tenantRepository_findBySlug() {
        // tenant table has no FORCE RLS — owner bypasses
        var tenant = tenantRepo.findBySlug("adesso");
        assertThat(tenant).isPresent();
        assertThat(tenant.get().getName()).isEqualTo("adesso SE");
    }

    @Test
    void itemRepository_findByTenantId_withRls() {
        activateTenant();
        List<TprItem> items = itemRepo.findAllByTenantId(TestSeeds.TENANT_ADESSO);
        assertThat(items).hasSize(9);
    }

    @Test
    void itemRepository_withoutTenantContext_returnsEmpty() {
        // No tenant context set — RLS blocks all rows
        List<TprItem> items = itemRepo.findAllByTenantId(TestSeeds.TENANT_ADESSO);
        assertThat(items).isEmpty();
    }

    @Test
    void versionRepository_findByItemId() {
        activateTenant();
        List<TprItemVersion> versions = versionRepo.findByItemId(TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT);
        assertThat(versions).hasSize(1);
        assertThat(versions.get(0).getLifecycle().name()).isEqualTo("PUBLISHED");
    }
}
