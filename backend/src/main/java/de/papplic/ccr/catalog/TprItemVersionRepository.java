package de.papplic.ccr.catalog;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TprItemVersionRepository extends JpaRepository<TprItemVersion, UUID> {
    List<TprItemVersion> findByItemId(UUID itemId);
    Optional<TprItemVersion> findByItemIdAndVersionNumber(UUID itemId, String versionNumber);
    Optional<TprItemVersion> findFirstByItemIdAndChannelAndLifecycleOrderByCreatedAtDesc(
            UUID itemId, Channel channel, Lifecycle lifecycle);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from TprItemVersion v where v.id = :versionId")
    Optional<TprItemVersion> findByIdForUpdate(@Param("versionId") UUID versionId);
    List<TprItemVersion> findByItemIdInAndChannelAndLifecycle(
            Collection<UUID> itemIds, Channel channel, Lifecycle lifecycle);
}
