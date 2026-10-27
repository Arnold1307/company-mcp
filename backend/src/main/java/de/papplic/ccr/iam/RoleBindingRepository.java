package de.papplic.ccr.iam;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RoleBindingRepository extends JpaRepository<RoleBinding, UUID> {
    List<RoleBinding> findByUserId(UUID userId);
    List<RoleBinding> findByUserIdAndScopeType(UUID userId, ScopeType scopeType);
    List<RoleBinding> findByScopeTypeAndScopeId(ScopeType scopeType, UUID scopeId);
    void deleteByScopeTypeAndScopeId(ScopeType scopeType, UUID scopeId);
    List<RoleBinding> findByTenantId(UUID tenantId);
    Optional<RoleBinding> findByUserIdAndScopeTypeAndScopeId(UUID userId, ScopeType scopeType, UUID scopeId);
    long countByTenantIdAndScopeTypeAndRole(UUID tenantId, ScopeType scopeType, Role role);
}
