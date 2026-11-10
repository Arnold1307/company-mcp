package de.papplic.ccr.catalog;

import de.papplic.ccr.audit.AuditEventService;
import de.papplic.ccr.iam.ScopeType;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.resolution.ResolutionCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ItemServiceTest {

    @Mock
    private TprItemRepository itemRepo;
    @Mock
    private SubscriptionRepository subscriptionRepo;
    @Mock
    private TenantContext tenantContext;
    @Mock
    private ResolutionCache cache;
    @Mock
    private AuditEventService auditEventService;

    private ItemService service;

    @BeforeEach
    void setUp() {
        service = new ItemService(itemRepo, subscriptionRepo, tenantContext, cache, auditEventService);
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
    void findPageByFilters_delegatesToRepository() {
        UUID tenantId = UUID.randomUUID();
        TprItem item = new TprItem();
        Pageable pageable = PageRequest.of(0, 10);
        Page<TprItem> page = new PageImpl<>(List.of(item), pageable, 1);

        when(itemRepo.findPageByFilters(tenantId, ItemType.TOOL, ScopeType.TENANT, tenantId, pageable))
                .thenReturn(page);

        Page<TprItem> result = service.findPageByFilters(tenantId, ItemType.TOOL, ScopeType.TENANT, tenantId, pageable);

        assertThat(result.getContent()).containsExactly(item);
        assertThat(result.getTotalElements()).isEqualTo(1);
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
