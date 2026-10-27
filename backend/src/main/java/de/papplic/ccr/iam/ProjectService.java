package de.papplic.ccr.iam;

import de.papplic.ccr.catalog.TprItemRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ProjectService {

    private final ProjectRepository projectRepo;
    private final TprItemRepository itemRepo;
    private final RoleBindingRepository roleBindingRepo;

    @Transactional
    public Project create(UUID tenantId, String slug, String name) {
        if (projectRepo.findByTenantIdAndSlug(tenantId, slug).isPresent()) {
            throw new IllegalStateException("Project with slug already exists: " + slug);
        }
        var project = new Project();
        project.setTenantId(tenantId);
        project.setSlug(slug);
        project.setName(name);
        project.setCreatedAt(Instant.now());
        return projectRepo.save(project);
    }

    @Transactional
    public Project rename(UUID tenantId, String slug, String newName) {
        var project = projectRepo.findByTenantIdAndSlug(tenantId, slug)
                .orElseThrow(() -> new NoSuchElementException("Project not found: " + slug));
        project.setName(newName);
        return projectRepo.save(project);
    }

    @Transactional
    public void delete(UUID tenantId, String slug) {
        var project = projectRepo.findByTenantIdAndSlug(tenantId, slug)
                .orElseThrow(() -> new NoSuchElementException("Project not found: " + slug));
        var items = itemRepo.findByTenantIdAndScopeTypeAndScopeId(tenantId, ScopeType.PROJECT, project.getId());
        if (!items.isEmpty()) {
            throw new IllegalStateException("Cannot delete project with existing items: " + slug);
        }
        var bindings = roleBindingRepo.findByScopeTypeAndScopeId(ScopeType.PROJECT, project.getId());
        roleBindingRepo.deleteAll(bindings);

        projectRepo.delete(project);
    }
}
