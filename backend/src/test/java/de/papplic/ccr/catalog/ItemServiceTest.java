package de.papplic.ccr.catalog;

import de.papplic.ccr.iam.ScopeType;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.iam.exception.ForbiddenException;
import de.papplic.ccr.resolution.ResolutionCache;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/**
 * Unit tests for the tenant-ownership (IDOR) checks in {@link ItemService}.
 * Repositories and collaborators are mocked so the pure "does this item belong
 * to the caller's tenant?" decision is exercised without a live database. This
 * simulates the defense-in-depth scenario where RLS has been bypassed and the
 * repository returns a row from a foreign tenant.
 */
class ItemServiceTest {

    private final TprItemRepository itemRepo = mock(TprItemRepository.class);
    private final SubscriptionRepository subscriptionRepo = mock(SubscriptionRepository.class);
    private final TenantContext tenantContext = mock(TenantContext.class);
    private final ResolutionCache cache = mock(ResolutionCache.class);

    private final ItemService service =
            new ItemService(itemRepo, subscriptionRepo, tenantContext, cache);

    @Test
    void findByIdReturnsItemWhenTenantMatches() {
        UUID tenantId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        TprItem item = new TprItem();
        item.setTenantId(tenantId);
        when(itemRepo.findById(itemId)).thenReturn(Optional.of(item));

        TprItem result = service.findById(tenantId, itemId);

        assertThat(result).isSameAs(item);
    }

    @Test
    void findByIdThrowsForbiddenWhenTenantMismatch() {
        UUID callerTenant = UUID.randomUUID();
        UUID foreignTenant = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        TprItem item = new TprItem();
        item.setTenantId(foreignTenant);
        when(itemRepo.findById(itemId)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> service.findById(callerTenant, itemId))
                .isInstanceOf(ForbiddenException.class)
                .hasMessageContaining(itemId.toString());
    }

    @Test
    void findByFilters_delegatesToRepository() {
        UUID tenantId = UUID.randomUUID();
        TprItem item = new TprItem();
        when(itemRepo.findByFilters(tenantId, ItemType.TOOL, ScopeType.TENANT, tenantId))
                .thenReturn(List.of(item));

        List<TprItem> result = service.findByFilters(tenantId, ItemType.TOOL, ScopeType.TENANT, tenantId);

        assertThat(result).containsExactly(item);
        verify(tenantContext).activate(tenantId);
    }

    @Test
    void update_rejectsBlankDisplayName() {
        UUID tenantId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();

        assertThatThrownBy(() -> service.update(tenantId, itemId, "  ", "desc"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("displayName");
    }
}
