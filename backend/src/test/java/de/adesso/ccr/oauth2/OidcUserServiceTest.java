package de.adesso.ccr.oauth2;

import de.adesso.ccr.BaseIntegrationTest;
import de.adesso.ccr.TestSeeds;
import de.adesso.ccr.iam.AppRole;
import de.adesso.ccr.iam.AppUser;
import de.adesso.ccr.iam.AppUserRepository;
import de.adesso.ccr.iam.Role;
import de.adesso.ccr.iam.RoleBinding;
import de.adesso.ccr.iam.RoleBindingRepository;
import de.adesso.ccr.iam.ScopeType;
import de.adesso.ccr.iam.TenantContext;
import de.adesso.ccr.iam.TprPrincipal;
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
                TestSeeds.TENANT_ADESSO, oid, "dave@adesso.de", "Dave Developer", AppRole.EDITOR);

        assertThat(user.getId()).isNotNull();
        assertThat(user.getTenantId()).isEqualTo(TestSeeds.TENANT_ADESSO);
        assertThat(user.getOauth2Id()).isEqualTo(oid);
        assertThat(user.getEmail()).isEqualTo("dave@adesso.de");
        assertThat(user.getUsername()).isEqualTo("Dave Developer");
    }

    @Test
    void ensureUserExists_newUser_assignsRoleAndTenantBinding() {
        String oid = newOid();

        AppUser user = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_ADESSO, oid, "erin@adesso.de", "Erin Admin", AppRole.ADMIN);

        assertThat(user.getAppRole()).isEqualTo(AppRole.ADMIN);
        Optional<RoleBinding> binding = tenantBinding(user);
        assertThat(binding).isPresent();
        assertThat(binding.get().getRole()).isEqualTo(Role.ADMIN);
        assertThat(binding.get().getScopeType()).isEqualTo(ScopeType.TENANT);
        assertThat(binding.get().getScopeId()).isEqualTo(TestSeeds.TENANT_ADESSO);
    }

    @Test
    void ensureUserExists_nullRole_defaultsToViewer() {
        String oid = newOid();

        AppUser user = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_ADESSO, oid, "frank@adesso.de", "Frank", null);

        assertThat(user.getAppRole()).isEqualTo(AppRole.VIEWER);
        assertThat(tenantBinding(user)).map(RoleBinding::getRole).contains(Role.VIEWER);
    }

    @Test
    void ensureUserExists_reLogin_isIdempotent_noDuplicateUser() {
        tenantContext.activate(TestSeeds.TENANT_ADESSO);
        long before = userRepository.count();
        String oid = newOid();

        AppUser first = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_ADESSO, oid, "grace@adesso.de", "Grace", AppRole.VIEWER);
        assertThat(userRepository.count()).isEqualTo(before + 1);

        AppUser second = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_ADESSO, oid, "grace@adesso.de", "Grace", AppRole.VIEWER);

        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(userRepository.count()).isEqualTo(before + 1);
    }

    @Test
    void ensureUserExists_existingUser_upgradesRole_updatesBinding() {
        String oid = newOid();
        AppUser created = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_ADESSO, oid, "heidi@adesso.de", "Heidi", AppRole.VIEWER);
        assertThat(tenantBinding(created)).map(RoleBinding::getRole).contains(Role.VIEWER);

        AppUser upgraded = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_ADESSO, oid, "heidi@adesso.de", "Heidi", AppRole.ADMIN);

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
                TestSeeds.TENANT_ADESSO, oid, "ivan@adesso.de", "Ivan", AppRole.EDITOR);
        assertThat(tenantBinding(created)).isPresent();

        AppUser downgraded = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_ADESSO, oid, "ivan@adesso.de", "Ivan", AppRole.NONE);

        assertThat(downgraded.getAppRole()).isEqualTo(AppRole.NONE);
        assertThat(tenantBinding(downgraded)).isEmpty();
    }

    @Test
    void ensureUserExists_existingUser_updatesEmailWhenChanged() {
        String oid = newOid();
        AppUser created = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_ADESSO, oid, "old@adesso.de", "Judy", AppRole.VIEWER);

        AppUser updated = oidcUserService.ensureUserExists(
                TestSeeds.TENANT_ADESSO, oid, "new@adesso.de", "Judy", AppRole.VIEWER);

        assertThat(updated.getId()).isEqualTo(created.getId());
        assertThat(updated.getEmail()).isEqualTo("new@adesso.de");
    }

    @Test
    void ensureUserExists_missingIdentifiers_throw() {
        assertThatThrownBy(() -> oidcUserService.ensureUserExists(
                null, newOid(), "x@adesso.de", "X", AppRole.VIEWER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tenantId");

        assertThatThrownBy(() -> oidcUserService.ensureUserExists(
                TestSeeds.TENANT_ADESSO, "  ", "x@adesso.de", "X", AppRole.VIEWER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("oid");
    }

    @Test
    void toProvisionedPrincipal_fromClaims_provisionsUserAndBuildsPrincipal() {
        String oid = newOid();
        Map<String, Object> claims = Map.of(
                JwtTokenExtractor.CLAIM_TENANT_ID, TestSeeds.TENANT_ADESSO.toString(),
                JwtTokenExtractor.CLAIM_OID, oid,
                JwtTokenExtractor.CLAIM_EMAIL, "mallory@adesso.de",
                JwtTokenExtractor.CLAIM_NAME, "Mallory",
                JwtTokenExtractor.CLAIM_ROLES, List.of("VIEWER", "ADMIN"));

        TprPrincipal principal = principalConverter.toProvisionedPrincipal(claims);

        assertThat(principal.tenantId()).isEqualTo(TestSeeds.TENANT_ADESSO);
        assertThat(principal.authorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_ADMIN");

        AppUser persisted = userRepository
                .findByTenantIdAndOauth2Id(TestSeeds.TENANT_ADESSO, oid)
                .orElseThrow();
        // principal is bound to the internal AppUser id, linked to the Entra oid
        assertThat(principal.userId()).isEqualTo(persisted.getId());
        assertThat(persisted.getAppRole()).isEqualTo(AppRole.ADMIN);
    }

    private Optional<RoleBinding> tenantBinding(AppUser user) {
        return roleBindingRepository.findByUserId(user.getId()).stream()
                .filter(b -> b.getScopeType() == ScopeType.TENANT
                        && TestSeeds.TENANT_ADESSO.equals(b.getScopeId()))
                .findFirst();
    }
}
