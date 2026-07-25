package de.papplic.ccr.iam;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {

    /** Look up a user by their Entra ID {@code oid} link within a tenant. */
    Optional<AppUser> findByTenantIdAndOauth2Id(UUID tenantId, String oauth2Id);

    /** Look up a user by email within a tenant (email is unique per tenant). */
    Optional<AppUser> findByTenantIdAndEmail(UUID tenantId, String email);
}
