package de.papplic.ccr.discover;

import de.papplic.ccr.common.ConflictException;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.discover.DiscoverModels.*;
import de.papplic.ccr.discover.GitProviderService.RemoteSkillFile;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.iam.exception.ForbiddenException;
import de.papplic.ccr.org.OrgModels.CategoryDto;
import de.papplic.ccr.org.OrgService;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.CreateSkillRequest;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillDetailDto;
import de.papplic.ccr.skillcatalog.SkillCatalogService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
public class DiscoverService {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final GitProviderService gitProviderService;
    private final SkillCatalogService catalogService;
    private final OrgService orgService;
    private final RBACAuthorizer rbac;
    private final Clock clock;

    private record RepoRow(UUID id, String fullName, String displayName, String description, Integer curatedOrder, UUID addedBy) {}

    public List<DiscoverRepoResponse> listRepos(TprPrincipal principal) {
        return tenantTx.run(principal, () -> {
            Set<UUID> favs = new HashSet<>(jdbc.sql("select repo_id from user_favorite_repo where user_id = ?")
                    .param(principal.userId()).query(UUID.class).list());
            return jdbc.sql("""
                            select id, full_name, display_name, description, curated_order, added_by
                            from discover_repo
                            order by case when curated_order is not null then 0 else 1 end,
                                     coalesce(curated_order, 999999),
                                     display_name""")
                    .query(this::mapRepo)
                    .list()
                    .stream()
                    .map(r -> new DiscoverRepoResponse(
                            r.id(), r.fullName(), r.displayName(), r.description(),
                            r.curatedOrder() != null, favs.contains(r.id())))
                    .toList();
        });
    }

    public DiscoverRepoResponse addRepo(TprPrincipal principal, AddRepoRequest request) {
        RepoPathValidator.requireSafeFullName(request.fullName());
        UUID id = UUID.randomUUID();
        tenantTx.runVoid(principal, () -> {
            boolean exists = jdbc.sql("select count(*) from discover_repo where full_name = ?")
                    .param(request.fullName().trim()).query(Integer.class).single() > 0;
            if (exists) {
                throw new ConflictException("Repository bereits registriert: " + request.fullName().trim());
            }
            jdbc.sql("""
                            insert into discover_repo (id, tenant_id, full_name, display_name, description, added_by, created_at)
                            values (?, ?, ?, ?, ?, ?, ?)""")
                    .params(id, principal.tenantId(), request.fullName().trim(), request.displayName().trim(),
                            request.description(), principal.userId(), Timestamp.from(Instant.now(clock)))
                    .update();
        });
        return new DiscoverRepoResponse(id, request.fullName().trim(), request.displayName().trim(),
                request.description(), false, false);
    }

    public void deleteRepo(TprPrincipal principal, UUID repoId) {
        tenantTx.runVoid(principal, () -> {
            RepoRow repo = findRepoInTx(repoId);
            if (repo.curatedOrder() != null) {
                throw new ForbiddenException("Curated repositories cannot be deleted");
            }
            boolean isAdmin = rbac.hasRole(principal, Role.ADMIN, Role.PLATFORM_ADMIN);
            if (!isAdmin && !principal.userId().equals(repo.addedBy())) {
                throw new ForbiddenException("Only the creator or an admin can delete this repository");
            }
            jdbc.sql("delete from discover_repo where id = ?").param(repoId).update();
        });
    }

    public List<RemoteSkillResponse> listSkills(TprPrincipal principal, UUID repoId) {
        RepoRow repo = tenantTx.run(principal, () -> findRepoInTx(repoId));
        List<RemoteSkillFile> files = gitProviderService.listSkillFiles(repo.fullName());
        Set<String> favPaths = tenantTx.run(principal, () -> new HashSet<>(jdbc.sql(
                        "select skill_path from user_favorite_skill where user_id = ? and repo_id = ?")
                .params(principal.userId(), repoId).query(String.class).list()));
        return files.stream()
                .map(f -> new RemoteSkillResponse(f.path(), f.name(), favPaths.contains(f.path())))
                .toList();
    }

    public String getSkillContent(TprPrincipal principal, UUID repoId, String path) {
        RepoRow repo = tenantTx.run(principal, () -> findRepoInTx(repoId));
        return gitProviderService.fetchFileContent(repo.fullName(), path);
    }

    public void toggleFavoriteRepo(TprPrincipal principal, UUID repoId, boolean add) {
        tenantTx.runVoid(principal, () -> {
            findRepoInTx(repoId);
            if (add) {
                jdbc.sql("insert into user_favorite_repo (tenant_id, user_id, repo_id) values (?, ?, ?) on conflict do nothing")
                        .params(principal.tenantId(), principal.userId(), repoId).update();
            } else {
                jdbc.sql("delete from user_favorite_repo where user_id = ? and repo_id = ?")
                        .params(principal.userId(), repoId).update();
            }
        });
    }

    public FavoriteSkillResponse favoriteSkill(TprPrincipal principal, FavoriteSkillRequest request) {
        return tenantTx.run(principal, () -> {
            findRepoInTx(request.repoId());
            Optional<FavoriteSkillResponse> existing = jdbc.sql("""
                            select id, repo_id, skill_path, title
                            from user_favorite_skill
                            where user_id = ? and repo_id = ? and skill_path = ?""")
                    .params(principal.userId(), request.repoId(), request.skillPath())
                    .query((rs, i) -> new FavoriteSkillResponse(
                            rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                            rs.getString(3), rs.getString(4)))
                    .optional();
            if (existing.isPresent()) return existing.get();
            UUID id = UUID.randomUUID();
            jdbc.sql("""
                            insert into user_favorite_skill (id, tenant_id, user_id, repo_id, skill_path, title, saved_at)
                            values (?, ?, ?, ?, ?, ?, ?)""")
                    .params(id, principal.tenantId(), principal.userId(), request.repoId(),
                            request.skillPath(), request.title().trim(), Timestamp.from(Instant.now(clock)))
                    .update();
            return new FavoriteSkillResponse(id, request.repoId(), request.skillPath(), request.title().trim());
        });
    }

    public void removeFavoriteSkill(TprPrincipal principal, UUID repoId, String skillPath) {
        tenantTx.runVoid(principal, () -> jdbc.sql(
                        "delete from user_favorite_skill where user_id = ? and repo_id = ? and skill_path = ?")
                .params(principal.userId(), repoId, skillPath).update());
    }

    public List<FavoriteSkillResponse> listFavoriteSkills(TprPrincipal principal) {
        return tenantTx.run(principal, () -> jdbc.sql("""
                        select id, repo_id, skill_path, title
                        from user_favorite_skill
                        where user_id = ?
                        order by saved_at desc""")
                .param(principal.userId())
                .query((rs, i) -> new FavoriteSkillResponse(
                        rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getString(3), rs.getString(4)))
                .list());
    }

    public SkillDetailDto importSkill(TprPrincipal principal, ImportSkillRequest request) {
        CategoryDto category = orgService.getCategory(principal.tenantId(), request.categoryId());
        boolean hasGovernanceRole = rbac.hasRole(principal, Role.EDITOR, Role.CURATOR, Role.ADMIN, Role.PLATFORM_ADMIN);
        boolean isTeamMember = category.ownerTeamId() != null
                && orgService.isTeamMember(principal.tenantId(), principal.userId(), category.ownerTeamId());
        if (!hasGovernanceRole && !isTeamMember) {
            throw new ForbiddenException("Keine Berechtigung zum Importieren in diese Kategorie.");
        }

        RepoRow repo = tenantTx.run(principal, () -> findRepoInTx(request.repoId()));
        String markdown = gitProviderService.fetchFileContent(repo.fullName(), request.skillPath());
        String[] parsed = parseFrontmatter(markdown, request.skillPath());
        String title = parsed[0];
        String description = parsed[1];
        String slug = title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        if (slug.isEmpty()) slug = "imported-skill";
        if (slug.length() < 3) slug = slug + "-skill";

        return catalogService.createDirectSkill(principal, new CreateSkillRequest(
                request.categoryId(), request.scopeId(), slug, title, description, markdown, List.of()));
    }

    private RepoRow findRepoInTx(UUID repoId) {
        return jdbc.sql("""
                        select id, full_name, display_name, description, curated_order, added_by
                        from discover_repo where id = ?""")
                .param(repoId).query(this::mapRepo).optional()
                .orElseThrow(() -> new NotFoundException("Repo not found: " + repoId));
    }

    private RepoRow mapRepo(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new RepoRow(
                rs.getObject(1, UUID.class),
                rs.getString(2),
                rs.getString(3),
                rs.getString(4),
                rs.getObject(5, Integer.class),
                rs.getObject(6, UUID.class));
    }

    private String[] parseFrontmatter(String markdown, String path) {
        String base = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
        String title = base.replace(".md", "");
        String description = "";
        if (markdown != null && markdown.startsWith("---")) {
            int endIndex = markdown.indexOf("---", 3);
            if (endIndex > 0) {
                String fm = markdown.substring(3, endIndex);
                for (String line : fm.split("\n")) {
                    String trimmed = line.trim();
                    if (trimmed.startsWith("name:")) {
                        title = trimmed.substring(5).trim();
                    } else if (trimmed.startsWith("description:")) {
                        String rawDesc = trimmed.substring(12).trim();
                        if (rawDesc.startsWith("\"") && rawDesc.endsWith("\"") && rawDesc.length() >= 2) {
                            rawDesc = rawDesc.substring(1, rawDesc.length() - 1).replace("\\\"", "\"");
                        }
                        description = rawDesc;
                    }
                }
            }
        } else if (markdown != null) {
            for (String line : markdown.split("\n")) {
                String trimmed = line.trim();
                if (trimmed.startsWith("# ")) {
                    title = trimmed.substring(2).trim();
                    break;
                }
            }
        }
        return new String[]{title, description};
    }
}
