package de.papplic.ccr.iam;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {

    /** Look up a user by their Entra ID {@code oid} link within a tenant. */
    Optional<AppUser> findByTenantIdAndOauth2Id(UUID tenantId, String oauth2Id);

    boolean existsByTenantIdAndUsername(UUID tenantId, String username);

    /** Look up a user by email within a tenant (email is unique per tenant). */
    Optional<AppUser> findByTenantIdAndEmail(UUID tenantId, String email);

    /** Look up a user by id, but only if it belongs to the given tenant. */
    Optional<AppUser> findByIdAndTenantId(UUID id, UUID tenantId);

    List<AppUser> findByTenantId(UUID tenantId);

    /**
     * Case-insensitive contains match on username or email within one tenant.
     * {@code pattern} must already be lower-cased, LIKE-escaped with {@code \} and wrapped in {@code %}.
     */
    @Query("""
            select u from AppUser u
            where u.tenantId = :tenantId
              and (lower(u.username) like :pattern escape '\\' or lower(u.email) like :pattern escape '\\')
            order by u.username
            """)
    List<AppUser> search(@Param("tenantId") UUID tenantId, @Param("pattern") String pattern, Pageable pageable);
}
