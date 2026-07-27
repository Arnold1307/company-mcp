package de.papplic.ccr.config;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.iam.exception.ForbiddenException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RBACAuthorizerTest extends BaseIntegrationTest {

    @Autowired
    RBACAuthorizer rbacAuthorizer;

    @Test
    void requireAdmin_withAdminRole_succeeds() {
        var principal = new TprPrincipal(
                TestSeeds.USER_ALICE, TestSeeds.TENANT_PAPPLIC, "alice",
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")), Map.of());

        assertThatCode(() -> rbacAuthorizer.requireAdmin(TestSeeds.TENANT_PAPPLIC, principal))
                .doesNotThrowAnyException();
    }

    @Test
    void requireAdmin_withoutAdminRole_throwsForbidden() {
        var principal = new TprPrincipal(
                TestSeeds.USER_CAROL, TestSeeds.TENANT_PAPPLIC, "carol",
                List.of(), Map.of());

        assertThatThrownBy(() -> rbacAuthorizer.requireAdmin(TestSeeds.TENANT_PAPPLIC, principal))
                .isInstanceOf(ForbiddenException.class)
                .hasMessageContaining("ADMIN");
    }

    @Test
    void requireEditor_withEditorRole_succeeds() {
        var principal = new TprPrincipal(
                TestSeeds.USER_BOB, TestSeeds.TENANT_PAPPLIC, "bob",
                List.of(new SimpleGrantedAuthority("ROLE_EDITOR")),
                Map.of(TestSeeds.PROJECT_DEMO_SHOP, Role.EDITOR));

        assertThatCode(() -> rbacAuthorizer.requireEditor(TestSeeds.PROJECT_DEMO_SHOP, principal))
                .doesNotThrowAnyException();
    }

    @Test
    void requireEditor_withAdminRole_succeeds() {
        // ADMIN in the project-role map satisfies the EDITOR-or-ADMIN requirement.
        var principal = new TprPrincipal(
                TestSeeds.USER_ALICE, TestSeeds.TENANT_PAPPLIC, "alice",
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")),
                Map.of(TestSeeds.PROJECT_DEMO_SHOP, Role.ADMIN));

        assertThatCode(() -> rbacAuthorizer.requireEditor(TestSeeds.PROJECT_DEMO_SHOP, principal))
                .doesNotThrowAnyException();
    }

    @Test
    void requireEditor_withoutRole_throwsForbidden() {
        var principal = new TprPrincipal(
                TestSeeds.USER_CAROL, TestSeeds.TENANT_PAPPLIC, "carol",
                List.of(), Map.of()); // carol has no project-role binding

        assertThatThrownBy(() -> rbacAuthorizer.requireEditor(TestSeeds.PROJECT_DEMO_SHOP, principal))
                .isInstanceOf(ForbiddenException.class)
                .hasMessageContaining("EDITOR");
    }
}
