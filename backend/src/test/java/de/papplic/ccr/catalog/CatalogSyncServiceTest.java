package de.papplic.ccr.catalog;

import de.papplic.ccr.iam.ScopeType;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.portal.dto.KanonSyncRequest;
import de.papplic.ccr.portal.dto.KanonSyncResponse;
import de.papplic.ccr.resolution.ResolutionCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CatalogSyncServiceTest {

    @Mock private TprItemRepository itemRepo;
    @Mock private TprItemVersionRepository versionRepo;
    @Mock private VersionService versionService;
    @Mock private TenantContext tenantContext;
    @Mock private ResolutionCache cache;

    private CatalogSyncService service;
    private final UUID tenantId = UUID.fromString("a1a1a1a1-0000-4000-8000-000000000001");

    @BeforeEach
    void setUp() {
        service = new CatalogSyncService(itemRepo, versionRepo, versionService, tenantContext, cache);
    }

    @Test
    void syncNewSkillCreatesItemAndPublishedVersion() {
        UUID itemId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        when(itemRepo.findByTenantIdAndNameAndScopeTypeAndScopeId(tenantId, "docker-master", ScopeType.TENANT, tenantId))
                .thenReturn(Optional.empty());

        when(itemRepo.save(any(TprItem.class))).thenAnswer(invocation -> {
            TprItem item = invocation.getArgument(0);
            item.setId(itemId);
            return item;
        });

        when(versionRepo.findByItemIdAndVersionNumber(itemId, "1.0.0"))
                .thenReturn(Optional.empty());

        TprItemVersion createdVersion = new TprItemVersion();
        createdVersion.setId(versionId);
        createdVersion.setItemId(itemId);
        createdVersion.setVersionNumber("1.0.0");
        createdVersion.setLifecycle(Lifecycle.DRAFT);
        when(versionService.create(tenantId, itemId, "1.0.0", ContentType.SKILL_MARKDOWN, "# Docker Master"))
                .thenReturn(createdVersion);

        TprItemVersion publishedVersion = new TprItemVersion();
        publishedVersion.setId(versionId);
        publishedVersion.setItemId(itemId);
        publishedVersion.setVersionNumber("1.0.0");
        publishedVersion.setLifecycle(Lifecycle.PUBLISHED);
        when(versionService.publish(tenantId, versionId)).thenReturn(publishedVersion);

        KanonSyncRequest req = new KanonSyncRequest(
                "docker-master",
                "Docker Master",
                "1.0.0",
                "Docker container skill",
                "# Docker Master",
                "RESOURCE",
                "TENANT",
                tenantId,
                tenantId,
                "88caf7300383c286cf933c08da8bb7b2a978fea6b7f6990c1e66476ee9a99265"
        );

        KanonSyncResponse resp = service.syncFromKanon(req);

        assertThat(resp.success()).isTrue();
        assertThat(resp.name()).isEqualTo("docker-master");
        assertThat(resp.version()).isEqualTo("1.0.0");
        assertThat(resp.status()).isEqualTo("PUBLISHED");
        assertThat(resp.itemId()).isEqualTo(itemId);
        assertThat(resp.versionId()).isEqualTo(versionId);

        verify(tenantContext).activate(tenantId);
        verify(cache).invalidateTenant(tenantId);

        ArgumentCaptor<TprItem> itemCaptor = ArgumentCaptor.forClass(TprItem.class);
        verify(itemRepo).save(itemCaptor.capture());
        assertThat(itemCaptor.getValue().getType()).isEqualTo(ItemType.RESOURCE);
        assertThat(itemCaptor.getValue().getScopeType()).isEqualTo(ScopeType.TENANT);
    }

    @Test
    void syncExistingSkillUpdatesItemAndPublishesNewVersion() {
        UUID itemId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        TprItem existingItem = new TprItem();
        existingItem.setId(itemId);
        existingItem.setName("docker-master");
        existingItem.setDisplayName("Old Name");
        existingItem.setTenantId(tenantId);
        existingItem.setScopeType(ScopeType.TENANT);
        existingItem.setScopeId(tenantId);

        when(itemRepo.findByTenantIdAndNameAndScopeTypeAndScopeId(tenantId, "docker-master", ScopeType.TENANT, tenantId))
                .thenReturn(Optional.of(existingItem));
        when(itemRepo.save(existingItem)).thenReturn(existingItem);

        when(versionRepo.findByItemIdAndVersionNumber(itemId, "2.0.0"))
                .thenReturn(Optional.empty());

        TprItemVersion createdVersion = new TprItemVersion();
        createdVersion.setId(versionId);
        createdVersion.setItemId(itemId);
        createdVersion.setVersionNumber("2.0.0");
        when(versionService.create(tenantId, itemId, "2.0.0", ContentType.SKILL_MARKDOWN, "# Docker 2.0"))
                .thenReturn(createdVersion);

        TprItemVersion publishedVersion = new TprItemVersion();
        publishedVersion.setId(versionId);
        publishedVersion.setItemId(itemId);
        publishedVersion.setVersionNumber("2.0.0");
        publishedVersion.setLifecycle(Lifecycle.PUBLISHED);
        when(versionService.publish(tenantId, versionId)).thenReturn(publishedVersion);

        KanonSyncRequest req = new KanonSyncRequest(
                "docker-master",
                "Docker Master Updated",
                "2.0.0",
                "Updated description",
                "# Docker 2.0",
                "RESOURCE",
                "TENANT",
                tenantId,
                tenantId,
                "9d5a7bee466e4c3488b70d9640c48b885ee14821c0e5092aa051df8964ddefb5"
        );

        KanonSyncResponse resp = service.syncFromKanon(req);

        assertThat(resp.success()).isTrue();
        assertThat(resp.version()).isEqualTo("2.0.0");
        assertThat(existingItem.getDisplayName()).isEqualTo("Docker Master Updated");
        assertThat(existingItem.getDescription()).isEqualTo("Updated description");
        verify(cache).invalidateTenant(tenantId);
    }
}