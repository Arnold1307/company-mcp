package de.papplic.ccr.iam;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PersonalAccessTokenRepository extends JpaRepository<PersonalAccessToken, UUID> {
    Optional<PersonalAccessToken> findByTokenHash(String tokenHash);
    List<PersonalAccessToken> findByUserId(UUID userId);

    /**
     * Deletes the token only if it belongs to {@code userId}. Returns the number of rows
     * removed, so {@code 0} means "not found or not yours" and callers cannot tell the two apart.
     */
    long deleteByIdAndUserId(UUID id, UUID userId);
}
