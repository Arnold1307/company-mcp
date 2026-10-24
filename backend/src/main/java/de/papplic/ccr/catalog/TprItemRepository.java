package de.papplic.ccr.catalog;

import de.papplic.ccr.iam.ScopeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface TprItemRepository extends JpaRepository<TprItem, UUID> {
    List<TprItem> findAllByTenantId(UUID tenantId);
    List<TprItem> findByScopeTypeAndScopeId(ScopeType scopeType, UUID scopeId);
    List<TprItem> findByTenantIdAndScopeTypeAndScopeId(UUID tenantId, ScopeType scopeType, UUID scopeId);

    @Query("""
        SELECT i FROM TprItem i
        WHERE i.tenantId = :tenantId
          AND (:type IS NULL OR i.type = :type)
          AND (:scopeType IS NULL OR i.scopeType = :scopeType)
          AND (:scopeId IS NULL OR i.scopeId = :scopeId)
        ORDER BY i.name ASC
    """)
    List<TprItem> findByFilters(
            @Param("tenantId") UUID tenantId,
            @Param("type") ItemType type,
            @Param("scopeType") ScopeType scopeType,
            @Param("scopeId") UUID scopeId
    );
}
