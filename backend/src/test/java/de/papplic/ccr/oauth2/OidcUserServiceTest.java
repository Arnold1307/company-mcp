package de.papplic.ccr.oauth2;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.iam.AppRole;
import de.papplic.ccr.iam.AppUser;
import de.papplic.ccr.iam.AppUserRepository;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.RoleBinding;
import de.papplic.ccr.iam.RoleBindingRepository;
import de.papplic.ccr.iam.ScopeType;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.iam.TprPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integration tests for {@link OidcUserService} (user provisioning) and its collaboration
 * with {@link RoleProvisioner} (role assignment + tenant role-binding sync), plus the
 * end-to-end {@link OAuthUserPrincipalConverter#toProvisionedPrincipal(Map)} path that the
 * Task 2 OAuth2 callback drives.
 */
@SpringBootTest
@Transactional
class OidcUserServiceTest extends BaseIntegrationTest {

    @Autowired OidcUserService oidcUserService;
    @Autowired OAuthUserPrincipalConverter principalConverter;
    @Autowired AppUserRepository userRepository;
    @Autowired RoleBindingRepository roleBindingRepository;
    @Autowired TenantContext tenantContext;

    private static String newOid() {
        return UUID.randomUUID().toString();
    }

    @Test
    void ensureUserExists_newUser_createsLinkedAppUser() {
        String oid = newOid();

        AppUser user = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_PAPPLIC, oid, "dave@example.com", "Dave Developer", AppRole.EDITOR);

        assertThat(user.getId()).isNotNull();
        assertThat(user.getTenantId()).isEqualTo(TestSeeds.TENANT_PAPPLIC);
        assertThat(user.getOauth2Id()).isEqualTo(oid);
        assertThat(user.getEmail()).isEqualTo("dave@example.com");
        assertThat(user.getUsername()).isEqualTo("Dave Developer");
    }

    @Test
    void ensureUserExists_newUser_assignsRoleAndTenantBinding() {
        String oid = newOid();

        AppUser user = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_PAPPLIC, oid, "erin@example.com", "Erin Admin", AppRole.ADMIN);

        assertThat(user.getAppRole()).isEqualTo(AppRole.ADMIN);
        Optional<RoleBinding> binding = tenantBinding(user);
        assertThat(binding).isPresent();
        assertThat(binding.get().getRole()).isEqualTo(Role.ADMIN);
        assertThat(binding.get().getScopeType()).isEqualTo(ScopeType.TENANT);
        assertThat(binding.get().getScopeId()).isEqualTo(TestSeeds.TENANT_PAPPLIC);
    }

    @Test
    void ensureUserExists_nullRole_defaultsToViewer() {
        String oid = newOid();

        AppUser user = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_PAPPLIC, oid, "frank@example.com", "Frank", null);

        assertThat(user.getAppRole()).isEqualTo(AppRole.VIEWER);
        assertThat(tenantBinding(user)).map(RoleBinding::getRole).contains(Role.VIEWER);
    }

    @Test
    void ensureUserExists_reLogin_isIdempotent_noDuplicateUser() {
        tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
        long before = userRepository.count();
        String oid = newOid();

        AppUser first = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_PAPPLIC, oid, "grace@example.com", "Grace", AppRole.VIEWER);
        assertThat(userRepository.count()).isEqualTo(before + 1);

        AppUser second = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_PAPPLIC, oid, "grace@example.com", "Grace", AppRole.VIEWER);

        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(userRepository.count()).isEqualTo(before + 1);
    }

    @Test
    void ensureUserExists_existingUser_upgradesRole_updatesBinding() {
        String oid = newOid();
        AppUser created = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_PAPPLIC, oid, "heidi@example.com", "Heidi", AppRole.VIEWER);
        assertThat(tenantBinding(created)).map(RoleBinding::getRole).contains(Role.VIEWER);

        AppUser upgraded = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_PAPPLIC, oid, "heidi@example.com", "Heidi", AppRole.ADMIN);

        assertThat(upgraded.getId()).isEqualTo(created.getId());
        assertThat(upgraded.getAppRole()).isEqualTo(AppRole.ADMIN);
        // exactly one tenant binding, now ADMIN (not a second row)
        List<RoleBinding> tenantBindings = roleBindingRepository.findByUserId(upgraded.getId()).stream()
                .filter(b -> b.getScopeType() == ScopeType.TENANT)
                .toList();
        assertThat(tenantBindings).hasSize(1);
        assertThat(tenantBindings.get(0).getRole()).isEqualTo(Role.ADMIN);
    }

    @Test
    void ensureUserExists_roleDowngradedToNone_removesTenantBinding() {
        String oid = newOid();
        AppUser created = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_PAPPLIC, oid, "ivan@example.com", "Ivan", AppRole.EDITOR);
        assertThat(tenantBinding(created)).isPresent();

        AppUser downgraded = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_PAPPLIC, oid, "ivan@example.com", "Ivan", AppRole.NONE);

        assertThat(downgraded.getAppRole()).isEqualTo(AppRole.NONE);
        assertThat(tenantBinding(downgraded)).isEmpty();
    }

    @Test
    void ensureUserExists_existingUser_updatesEmailWhenChanged() {
        String oid = newOid();
        AppUser created = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_PAPPLIC, oid, "old@example.com", "Judy", AppRole.VIEWER);

        AppUser updated = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_PAPPLIC, oid, "new@example.com", "Judy", AppRole.VIEWER);

        assertThat(updated.getId()).isEqualTo(created.getId());
        assertThat(updated.getEmail()).isEqualTo("new@example.com");
    }

    @Test
    void ensureUserExists_missingIdentifiers_throw() {
        assertThatThrownBy(() -> oidcUserService.ensureUserExists(
                null, newOid(), "x@example.com", "X", AppRole.VIEWER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tenantId");

        assertThatThrownBy(() -> oidcUserService.ensureUserExists(
                TestSeeds.TENANT_PAPPLIC, "  ", "x@example.com", "X", AppRole.VIEWER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("oid");
    }

    @Test
    void toProvisionedPrincipal_fromClaims_provisionsUserAndBuildsPrincipal() {
        String oid = newOid();
        Map<String, Object> claims = Map.of(
                JwtTokenExtractor.CLAIM_TENANT_ID, TestSeeds.TENANT_PAPPLIC.toString(),
                JwtTokenExtractor.CLAIM_OID, oid,
                JwtTokenExtractor.CLAIM_EMAIL, "mallory@example.com",
                JwtTokenExtractor.CLAIM_NAME, "Mallory",
                JwtTokenExtractor.CLAIM_ROLES, List.of("VIEWER", "ADMIN"));

        TprPrincipal principal = principalConverter.toProvisionedPrincipal(claims);

        assertThat(principal.tenantId()).isEqualTo(TestSeeds.TENANT_PAPPLIC);
        assertThat(principal.authorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_ADMIN");

        AppUser persisted = userRepository
                .findByTenantIdAndOauth2Id(TestSeeds.TENANT_PAPPLIC, oid)
                .orElseThrow();
        // principal is bound to the internal AppUser id, linked to the Entra oid
        assertThat(principal.userId()).isEqualTo(persisted.getId());
        assertThat(persisted.getAppRole()).isEqualTo(AppRole.ADMIN);
    }

    private Optional<RoleBinding> tenantBinding(AppUser user) {
        return roleBindingRepository.findByUserId(user.getId()).stream()
                .filter(b -> b.getScopeType() == ScopeType.TENANT
                        && TestSeeds.TENANT_PAPPLIC.equals(b.getScopeId()))
                .findFirst();
    }
}
