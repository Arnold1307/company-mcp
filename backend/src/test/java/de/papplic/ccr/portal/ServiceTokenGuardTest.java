package de.papplic.ccr.portal;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ServiceTokenGuardTest {

    private static final UUID TENANT_A = UUID.fromString("a1a1a1a1-0000-4000-8000-000000000001");
    private static final UUID TENANT_B = UUID.fromString("a1a1a1a1-0000-4000-8000-000000000002");

    @Test
    void globalTokenMatchesAnyTenantButNotTenantlessCallers() {
        ServiceTokenGuard guard = new ServiceTokenGuard("global-secret");

        assertThat(guard.matches("global-secret")).isTrue();
        assertThat(guard.allowsTenant("global-secret", TENANT_A)).isTrue();
        assertThat(guard.allowsTenant("global-secret", null)).isTrue();
        assertThat(guard.matches("wrong")).isFalse();
    }

    @Test
    void blankConfiguredTokenNeverGrantsAccess() {
        ServiceTokenGuard guard = new ServiceTokenGuard("   ");

        assertThat(guard.matches("   ")).isFalse();
        assertThat(guard.allowsTenant("", TENANT_A)).isFalse();
    }

    @Test
    void tenantTokenOnlyPassesForItsOwnTenant() {
        ServiceTokenService service = mock(ServiceTokenService.class);
        when(service.resolveTenant(anyString())).thenReturn(Optional.of(TENANT_A));
        ServiceTokenGuard guard = new ServiceTokenGuard("global-secret", service);

        assertThat(guard.allowsTenant("cst_tenant-a", TENANT_A)).isTrue();
        assertThat(guard.allowsTenant("cst_tenant-a", TENANT_B)).isFalse();
        assertThat(guard.allowsTenant("cst_tenant-a", null)).isFalse();
    }

    @Test
    void tenantTokenIsNeverAcceptedByGlobalOnlyCheck() {
        ServiceTokenService service = mock(ServiceTokenService.class);
        when(service.resolveTenant(anyString())).thenReturn(Optional.of(TENANT_A));
        ServiceTokenGuard guard = new ServiceTokenGuard("global-secret", service);

        assertThat(guard.matches("cst_tenant-a")).isFalse();
    }

    @Test
    void unknownOrRevokedTokenIsRejected() {
        ServiceTokenService service = mock(ServiceTokenService.class);
        when(service.resolveTenant(anyString())).thenReturn(Optional.empty());
        ServiceTokenGuard guard = new ServiceTokenGuard("global-secret", service);

        assertThat(guard.allowsTenant("cst_unknown", TENANT_A)).isFalse();
        assertThat(guard.allowsTenant(null, TENANT_A)).isFalse();
    }
}
