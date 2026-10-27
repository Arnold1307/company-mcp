package de.papplic.ccr.iam;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RoleBindingRepository extends JpaRepository<RoleBinding, UUID> {
    List<RoleBinding> findByUserId(UUID userId);
    List<RoleBinding> findByUserIdAndScopeType(UUID userId, ScopeType scopeType);
    List<RoleBinding> findByTenantId(UUID tenantId);
    Optional<RoleBinding> findByTenantIdAndUserIdAndScopeTypeAndScopeId(UUID tenantId, UUID userId,
                                                                       ScopeType scopeType, UUID scopeId);

    /**
     * Loads the bindings with the given scope and role and locks them ({@code SELECT ... FOR UPDATE}),
     * so two concurrent demotions of different admins cannot both pass the last-admin check.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<RoleBinding> findAllByTenantIdAndScopeTypeAndScopeIdAndRole(UUID tenantId, ScopeType scopeType,
                                                                     UUID scopeId, Role role);

    void deleteByTenantIdAndScopeTypeAndScopeId(UUID tenantId, ScopeType scopeType, UUID scopeId);
}
