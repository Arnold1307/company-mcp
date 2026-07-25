package de.papplic.ccr.oauth2;

import de.papplic.ccr.iam.AppRole;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pure unit tests for {@link RoleProvisioner#resolveAppRole} — no Spring context, no DB.
 * The role-binding sync behaviour is exercised in {@link OidcUserServiceTest}.
 */
class RoleProvisionerTest {

    // role-binding repository is not touched by resolveAppRole, so null is safe here.
    private final RoleProvisioner provisioner = new RoleProvisioner(null);

    @Test
    void resolveAppRole_picksMostPrivilegedRole() {
        assertThat(provisioner.resolveAppRole(List.of("VIEWER", "ADMIN", "EDITOR")))
                .isEqualTo(AppRole.ADMIN);
        assertThat(provisioner.resolveAppRole(List.of("VIEWER", "EDITOR")))
                .isEqualTo(AppRole.EDITOR);
        assertThat(provisioner.resolveAppRole(List.of("VIEWER")))
                .isEqualTo(AppRole.VIEWER);
    }

    @Test
    void resolveAppRole_stripsRolePrefixAndIsCaseInsensitive() {
        assertThat(provisioner.resolveAppRole(List.of("ROLE_admin")))
                .isEqualTo(AppRole.ADMIN);
        assertThat(provisioner.resolveAppRole(List.of("editor")))
                .isEqualTo(AppRole.EDITOR);
    }

    @Test
    void resolveAppRole_emptyOrNull_defaultsToViewer() {
        assertThat(provisioner.resolveAppRole(null)).isEqualTo(AppRole.VIEWER);
        assertThat(provisioner.resolveAppRole(List.of())).isEqualTo(AppRole.VIEWER);
    }

    @Test
    void resolveAppRole_unknownValues_areIgnored_defaultsToViewer() {
        assertThat(provisioner.resolveAppRole(List.of("Guest", "SuperUser")))
                .isEqualTo(AppRole.VIEWER);
        // a recognized NONE claim is honored over unknown noise
        assertThat(provisioner.resolveAppRole(List.of("Guest", "NONE")))
                .isEqualTo(AppRole.NONE);
    }
}
