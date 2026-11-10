package de.papplic.ccr.telemetry;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface TprUsageRepository extends JpaRepository<TprUsage, UUID> {
    boolean existsByProjectId(UUID projectId);
}
