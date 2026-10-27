package de.papplic.ccr.iam;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {

    /** Look up a user by their Entra ID {@code oid} link within a tenant. */
    Optional<AppUser> findByTenantIdAndOauth2Id(UUID tenantId, String oauth2Id);

    /** Look up a user by email within a tenant (email is unique per tenant). */
    Optional<AppUser> findByTenantIdAndEmail(UUID tenantId, String email);

    List<AppUser> findByTenantId(UUID tenantId);

    @Query("SELECT u FROM AppUser u WHERE u.tenantId = :tenantId AND (LOWER(u.username) LIKE LOWER(CONCAT('%', :q, '%')) OR LOWER(u.email) LIKE LOWER(CONCAT('%', :q, '%')))")
    List<AppUser> searchByTenantIdAndQuery(@Param("tenantId") UUID tenantId, @Param("q") String q);
}
