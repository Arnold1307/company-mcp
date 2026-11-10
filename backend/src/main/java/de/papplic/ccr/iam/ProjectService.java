package de.papplic.ccr.iam;

import de.papplic.ccr.catalog.TprItemRepository;
import de.papplic.ccr.telemetry.TprUsageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Project administration. Callers must run inside a transaction with the tenant RLS
 * context active and must have performed the ADMIN authorization check.
 */
@Service
@RequiredArgsConstructor
public class ProjectService {

    private final ProjectRepository projectRepo;
    private final TprItemRepository itemRepo;
    private final RoleBindingRepository roleBindingRepo;
    private final TprUsageRepository usageRepo;
    private final TenantAdminGuard tenantAdminGuard;

    /** Delegates to {@link TenantAdminGuard}: ADMIN on the tenant itself, not on a single project. */
    public void requireTenantAdmin(TprPrincipal principal) {
        tenantAdminGuard.requireTenantAdmin(principal);
    }

    public Project create(UUID tenantId, String slug, String name) {
        if (projectRepo.findByTenantIdAndSlug(tenantId, slug).isPresent()) {
            throw new IllegalStateException("Project slug already exists: " + slug);
        }
        var project = new Project();
        project.setTenantId(tenantId);
        project.setSlug(slug);
        project.setName(name);
        return projectRepo.saveAndFlush(project);
    }

    public Project rename(UUID tenantId, String slug, String name) {
        var project = require(tenantId, slug);
        project.setName(name);
        return projectRepo.saveAndFlush(project);
    }

    public void delete(UUID tenantId, String slug) {
        var project = require(tenantId, slug);
        if (!itemRepo.findByTenantIdAndScopeTypeAndScopeId(tenantId, ScopeType.PROJECT, project.getId()).isEmpty()) {
            throw new IllegalStateException("Project still has items: " + slug);
        }
        if (usageRepo.existsByProjectId(project.getId())) {
            throw new IllegalStateException("Project has usage history and cannot be deleted");
        }
        roleBindingRepo.deleteByTenantIdAndScopeTypeAndScopeId(tenantId, ScopeType.PROJECT, project.getId());
        projectRepo.delete(project);
        projectRepo.flush();
    }

    private Project require(UUID tenantId, String slug) {
        return projectRepo.findByTenantIdAndSlug(tenantId, slug)
                .orElseThrow(() -> new NoSuchElementException("Project not found: " + slug));
    }
}
