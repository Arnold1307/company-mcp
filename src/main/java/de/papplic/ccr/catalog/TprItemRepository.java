package de.papplic.ccr.catalog;

import de.papplic.ccr.iam.ScopeType;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface TprItemRepository extends JpaRepository<TprItem, UUID> {
    List<TprItem> findAllByTenantId(UUID tenantId);
    List<TprItem> findByScopeTypeAndScopeId(ScopeType scopeType, UUID scopeId);
    List<TprItem> findByTenantIdAndScopeTypeAndScopeId(UUID tenantId, ScopeType scopeType, UUID scopeId);
}
