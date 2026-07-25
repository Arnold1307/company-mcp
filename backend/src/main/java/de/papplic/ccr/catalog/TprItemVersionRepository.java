package de.papplic.ccr.catalog;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TprItemVersionRepository extends JpaRepository<TprItemVersion, UUID> {
    List<TprItemVersion> findByItemId(UUID itemId);
    Optional<TprItemVersion> findFirstByItemIdAndChannelAndLifecycleOrderByCreatedAtDesc(
            UUID itemId, Channel channel, Lifecycle lifecycle);
}
