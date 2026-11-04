package de.papplic.ccr.catalog;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TprItemVersionRepository extends JpaRepository<TprItemVersion, UUID> {
    List<TprItemVersion> findByItemId(UUID itemId);
    Optional<TprItemVersion> findByItemIdAndVersionNumber(UUID itemId, String versionNumber);
    Optional<TprItemVersion> findFirstByItemIdAndChannelAndLifecycleOrderByCreatedAtDesc(
            UUID itemId, Channel channel, Lifecycle lifecycle);
    List<TprItemVersion> findByItemIdInAndChannelAndLifecycle(
            Collection<UUID> itemIds, Channel channel, Lifecycle lifecycle);
}
