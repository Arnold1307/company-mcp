package de.papplic.ccr.catalog;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {
    List<Subscription> findByUserId(UUID userId);
    List<Subscription> findByItemId(UUID itemId);
    Optional<Subscription> findByUserIdAndItemId(UUID userId, UUID itemId);
}
