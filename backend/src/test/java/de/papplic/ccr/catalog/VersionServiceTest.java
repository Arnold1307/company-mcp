package de.papplic.ccr.catalog;

import de.papplic.ccr.audit.AuditEventService;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.iam.exception.ForbiddenException;
import de.papplic.ccr.resolution.ResolutionCache;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the tenant-ownership (IDOR) checks in {@link VersionService}.
 * The version carries its own {@code tenant_id}, so ownership is validated
 * directly against the loaded version even if RLS has been bypassed.
 */
class VersionServiceTest {

    private final TprItemVersionRepository versionRepo = mock(TprItemVersionRepository.class);
    private final TenantContext tenantContext = mock(TenantContext.class);
    private final ResolutionCache cache = mock(ResolutionCache.class);
    private final AuditEventService auditEventService = mock(AuditEventService.class);

    private final VersionService service =
            new VersionService(versionRepo, tenantContext, cache, auditEventService);

    @Test
    void findByIdReturnsVersionWhenTenantMatches() {
        UUID tenantId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        TprItemVersion version = new TprItemVersion();
        version.setTenantId(tenantId);
        when(versionRepo.findById(versionId)).thenReturn(Optional.of(version));

        TprItemVersion result = service.findById(tenantId, versionId);

        assertThat(result).isSameAs(version);
    }

    @Test
    void findByIdThrowsForbiddenWhenTenantMismatch() {
        UUID callerTenant = UUID.randomUUID();
        UUID foreignTenant = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        TprItemVersion version = new TprItemVersion();
        version.setTenantId(foreignTenant);
        when(versionRepo.findById(versionId)).thenReturn(Optional.of(version));

        assertThatThrownBy(() -> service.findById(callerTenant, versionId))
                .isInstanceOf(ForbiddenException.class)
                .hasMessageContaining(versionId.toString());
    }
}
