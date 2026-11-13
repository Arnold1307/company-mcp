package de.adesso.ccr.iam;

import de.adesso.ccr.BaseIntegrationTest;
import de.adesso.ccr.TestSeeds;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Rolle RELEASE_MANAGER (Entscheidung Q-4): Das Enum {@link Role} kennt den Wert, und die Datenbank
 * nimmt ihn für {@code role_binding.role} an. Eine Bindung mit RELEASE_MANAGER muss beim Laden als
 * {@link Role} zurückkommen.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RoleReleaseManagerIntegrationTest extends BaseIntegrationTest {

    private static final String RELEASE_MANAGER = "RELEASE_MANAGER";

    @Autowired
    private AppUserRepository userRepo;

    @Autowired
    private RoleBindingRepository roleBindingRepo;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private EntityManager entityManager;

    private final List<UUID> createdUsers = new ArrayList<>();

    @Test
    void role_enum_contains_release_manager() {
        assertThat(Role.valueOf(RELEASE_MANAGER).name()).isEqualTo("RELEASE_MANAGER");
    }

    @Test
    void release_manager_binding_is_accepted_by_database_and_loaded_as_role() {
        UUID userId = createUser();

        // Direkt per SQL, damit der Test prüft, was die Datenbank annimmt, und nicht die Java-Seite.
        transactionTemplate.executeWithoutResult(status -> {
            activate(TestSeeds.TENANT_ADESSO);
            entityManager.createNativeQuery(
                            "INSERT INTO role_binding (id, tenant_id, user_id, scope_type, scope_id, role) "
                                    + "VALUES (gen_random_uuid(), :tenant, :user, 'TENANT', :scope, :role)")
                    .setParameter("tenant", TestSeeds.TENANT_ADESSO)
                    .setParameter("user", userId)
                    .setParameter("scope", TestSeeds.TENANT_ADESSO)
                    .setParameter("role", RELEASE_MANAGER)
                    .executeUpdate();
        });

        List<RoleBinding> loaded = transactionTemplate.execute(status -> {
            activate(TestSeeds.TENANT_ADESSO);
            return roleBindingRepo.findByUserId(userId);
        });

        assertThat(loaded).singleElement()
                .extracting(RoleBinding::getRole)
                .isEqualTo(Role.valueOf(RELEASE_MANAGER));
    }

    @AfterEach
    void removeCreatedUsers() {
        if (createdUsers.isEmpty()) {
            return;
        }
        transactionTemplate.executeWithoutResult(status -> {
            activate(TestSeeds.TENANT_ADESSO);
            for (UUID userId : createdUsers) {
                roleBindingRepo.findByUserId(userId).forEach(roleBindingRepo::delete);
                userRepo.findById(userId).ifPresent(userRepo::delete);
            }
        });
        createdUsers.clear();
    }

    private UUID createUser() {
        return transactionTemplate.execute(status -> {
            activate(TestSeeds.TENANT_ADESSO);
            AppUser user = new AppUser();
            user.setTenantId(TestSeeds.TENANT_ADESSO);
            user.setUsername("role-rm-test-" + UUID.randomUUID());
            user.setEmail(user.getUsername() + "@example.test");
            user.setPasswordHash("unused");
            UUID id = userRepo.saveAndFlush(user).getId();
            createdUsers.add(id);
            return id;
        });
    }

    private void activate(UUID tenantId) {
        entityManager.createNativeQuery("SELECT set_config('app.current_tenant_id', :id, true)")
                .setParameter("id", tenantId.toString())
                .getSingleResult();
    }
}
