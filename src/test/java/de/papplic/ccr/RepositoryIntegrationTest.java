package de.papplic.ccr;

import de.papplic.ccr.iam.Tenant;
import de.papplic.ccr.iam.TenantRepository;
import de.papplic.ccr.catalog.TprItem;
import de.papplic.ccr.catalog.TprItemRepository;
import de.papplic.ccr.catalog.TprItemVersion;
import de.papplic.ccr.catalog.TprItemVersionRepository;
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
          .setParameter("id", TestSeeds.TENANT_PAPPLIC.toString())
          .getSingleResult();
    }

    @Test
    void tenantRepository_findBySlug() {
        // tenant table has no FORCE RLS — owner bypasses
        var tenant = tenantRepo.findBySlug("papplic");
        assertThat(tenant).isPresent();
        assertThat(tenant.get().getName()).isEqualTo("Papplic");
    }

    @Test
    void itemRepository_findByTenantId_withRls() {
        activateTenant();
        List<TprItem> items = itemRepo.findAllByTenantId(TestSeeds.TENANT_PAPPLIC);
        assertThat(items).hasSize(9);
    }

    @Test
    void itemRepository_withoutTenantContext_returnsEmpty() {
        // No tenant context set — RLS blocks all rows
        List<TprItem> items = itemRepo.findAllByTenantId(TestSeeds.TENANT_PAPPLIC);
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
