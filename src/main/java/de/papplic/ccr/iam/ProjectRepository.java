package de.papplic.ccr.iam;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectRepository extends JpaRepository<Project, UUID> {
    List<Project> findByTenantId(UUID tenantId);
    Optional<Project> findByTenantIdAndSlug(UUID tenantId, String slug);
}
