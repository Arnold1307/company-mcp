package de.papplic.ccr.org;

import de.papplic.ccr.common.ConflictException;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.iam.AppUser;
import de.papplic.ccr.iam.AppUserRepository;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.iam.exception.ForbiddenException;
import de.papplic.ccr.org.OrgModels.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrgService {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final AppUserRepository userRepository;

    public MeDto me(TprPrincipal principal) {
        return tenantTx.run(principal, () -> {
            AppUser user = userRepository.findById(principal.userId())
                    .orElseThrow(() -> new NotFoundException("User not found"));
            ensurePersonalScopeInTx(principal.tenantId(), principal.userId(), principal.username(),
                    user.getDisplayName() != null ? user.getDisplayName() : user.getUsername());
            List<String> roles = principal.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .map(a -> a.startsWith("ROLE_") ? a.substring(5) : a)
                    .sorted()
                    .toList();
            return new MeDto(
                    user.getId(),
                    principal.tenantId(),
                    user.getUsername(),
                    user.getDisplayName() != null ? user.getDisplayName() : user.getUsername(),
                    user.getEmail(),
                    user.getJobTitle(),
                    user.getAvatarColor(),
                    roles,
                    teamsOfUserInTx(principal.userId()),
                    visibleScopesInTx(principal.userId())
            );
        });
    }

    public List<TeamDto> listTeams(UUID tenantId) {
        return tenantTx.run(tenantId, () -> jdbc.sql("""
                        select t.id, t.name, t.description,
                               (select count(*) from team_membership m where m.team_id = t.id) as member_count,
                               t.created_at
                        from team t
                        order by t.name""")
                .query((rs, i) -> new TeamDto(
                        rs.getObject(1, UUID.class),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getInt(4),
                        rs.getTimestamp(5).toInstant()))
                .list());
    }

    public TeamDto getTeam(UUID tenantId, UUID teamId) {
        return tenantTx.run(tenantId, () -> jdbc.sql("""
                        select t.id, t.name, t.description,
                               (select count(*) from team_membership m where m.team_id = t.id) as member_count,
                               t.created_at
                        from team t where t.id = ?""")
                .param(teamId)
                .query((rs, i) -> new TeamDto(
                        rs.getObject(1, UUID.class),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getInt(4),
                        rs.getTimestamp(5).toInstant()))
                .optional()
                .orElseThrow(() -> new NotFoundException("Team not found: " + teamId)));
    }

    public TeamDto createTeam(UUID tenantId, CreateTeamRequest req) {
        UUID id = tenantTx.run(tenantId, () -> {
            Optional<UUID> existing = jdbc.sql("select id from team where lower(name) = lower(?)")
                    .param(req.name().trim()).query(UUID.class).optional();
            if (existing.isPresent()) {
                throw new ConflictException("Team existiert bereits: " + req.name().trim());
            }
            UUID newId = UUID.randomUUID();
            jdbc.sql("insert into team (id, tenant_id, name, description, created_at) values (?, ?, ?, ?, ?)")
                    .params(newId, tenantId, req.name().trim(), req.description(), java.sql.Timestamp.from(Instant.now()))
                    .update();
            return newId;
        });
        return getTeam(tenantId, id);
    }

    public TeamDto updateTeam(UUID tenantId, UUID teamId, UpdateTeamRequest req) {
        tenantTx.runVoid(tenantId, () -> {
            int updated = jdbc.sql("update team set name = ?, description = ? where id = ?")
                    .params(req.name().trim(), req.description(), teamId)
                    .update();
            if (updated == 0) {
                throw new NotFoundException("Team not found: " + teamId);
            }
        });
        return getTeam(tenantId, teamId);
    }

    public void deleteTeam(UUID tenantId, UUID teamId) {
        tenantTx.runVoid(tenantId, () -> {
            int deleted = jdbc.sql("delete from team where id = ?").param(teamId).update();
            if (deleted == 0) {
                throw new NotFoundException("Team not found: " + teamId);
            }
        });
    }

    public List<TeamMemberDto> listTeamMembers(UUID tenantId, UUID teamId) {
        return tenantTx.run(tenantId, () -> jdbc.sql("""
                        select u.id, u.username, coalesce(u.display_name, u.username), u.email, u.job_title, u.avatar_color
                        from team_membership m
                        join app_user u on u.id = m.user_id
                        where m.team_id = ?
                        order by u.username""")
                .param(teamId)
                .query((rs, i) -> new TeamMemberDto(
                        rs.getObject(1, UUID.class),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getString(6)))
                .list());
    }

    public void addTeamMember(UUID tenantId, UUID teamId, UUID userId) {
        tenantTx.runVoid(tenantId, () -> {
            jdbc.sql("select id from team where id = ?").param(teamId).query(UUID.class)
                    .optional().orElseThrow(() -> new NotFoundException("Team not found: " + teamId));
            jdbc.sql("select id from app_user where id = ?").param(userId).query(UUID.class)
                    .optional().orElseThrow(() -> new NotFoundException("User not found: " + userId));
            jdbc.sql("insert into team_membership (tenant_id, team_id, user_id) values (?, ?, ?) on conflict do nothing")
                    .params(tenantId, teamId, userId)
                    .update();
        });
    }

    public void removeTeamMember(UUID tenantId, UUID teamId, UUID userId) {
        tenantTx.runVoid(tenantId, () -> jdbc.sql("delete from team_membership where team_id = ? and user_id = ?")
                .params(teamId, userId).update());
    }

    public boolean isTeamMember(UUID tenantId, UUID userId, UUID teamId) {
        return tenantTx.run(tenantId, () -> jdbc.sql(
                        "select count(*) from team_membership where team_id = ? and user_id = ?")
                .params(teamId, userId).query(Integer.class).single() > 0);
    }

    public List<UUID> teamIdsOfUser(UUID tenantId, UUID userId) {
        return tenantTx.run(tenantId, () -> jdbc.sql("select team_id from team_membership where user_id = ?")
                .param(userId).query(UUID.class).list());
    }

    public List<CategoryDto> listCategories(UUID tenantId) {
        return tenantTx.run(tenantId, () -> jdbc.sql("""
                        select c.id, c.key, c.label, c.owner_team_id, t.name, c.sort_order, c.chip
                        from skill_category c
                        left join team t on t.id = c.owner_team_id
                        order by c.sort_order, c.label""")
                .query((rs, i) -> new CategoryDto(
                        rs.getObject(1, UUID.class),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getObject(4, UUID.class),
                        rs.getString(5),
                        rs.getInt(6),
                        rs.getBoolean(7)))
                .list());
    }

    public CategoryDto getCategory(UUID tenantId, UUID categoryId) {
        return tenantTx.run(tenantId, () -> jdbc.sql("""
                        select c.id, c.key, c.label, c.owner_team_id, t.name, c.sort_order, c.chip
                        from skill_category c
                        left join team t on t.id = c.owner_team_id
                        where c.id = ?""")
                .param(categoryId)
                .query((rs, i) -> new CategoryDto(
                        rs.getObject(1, UUID.class),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getObject(4, UUID.class),
                        rs.getString(5),
                        rs.getInt(6),
                        rs.getBoolean(7)))
                .optional()
                .orElseThrow(() -> new NotFoundException("Category not found: " + categoryId)));
    }

    public CategoryDto createCategory(UUID tenantId, CreateCategoryRequest req) {
        UUID id = tenantTx.run(tenantId, () -> {
            String key = req.key().trim().toLowerCase();
            if (jdbc.sql("select count(*) from skill_category where key = ?").param(key).query(Integer.class).single() > 0) {
                throw new ConflictException("Kategorie existiert bereits: " + key);
            }
            UUID newId = UUID.randomUUID();
            jdbc.sql("""
                            insert into skill_category (id, tenant_id, key, label, owner_team_id, sort_order, chip)
                            values (?, ?, ?, ?, ?, ?, ?)""")
                    .params(newId, tenantId, key, req.label().trim(), req.ownerTeamId(),
                            req.sortOrder() == null ? 0 : req.sortOrder(), req.chip() == null || req.chip())
                    .update();
            return newId;
        });
        return getCategory(tenantId, id);
    }

    public void deleteCategory(UUID tenantId, UUID categoryId) {
        tenantTx.runVoid(tenantId, () -> {
            int deleted = jdbc.sql("delete from skill_category where id = ?").param(categoryId).update();
            if (deleted == 0) {
                throw new NotFoundException("Category not found: " + categoryId);
            }
        });
    }

    public ScopeDto getScope(UUID tenantId, UUID scopeId) {
        return tenantTx.run(tenantId, () -> jdbc.sql("""
                        select id, level, key, name, mcp_path, project_id, owner_user_id
                        from skill_scope where id = ?""")
                .param(scopeId)
                .query((rs, i) -> new ScopeDto(
                        rs.getObject(1, UUID.class),
                        ScopeLevel.valueOf(rs.getString(2)),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getObject(6, UUID.class),
                        rs.getObject(7, UUID.class)))
                .optional()
                .orElseThrow(() -> new NotFoundException("Scope not found: " + scopeId)));
    }

    public ScopeDto getScopeByKey(UUID tenantId, String key) {
        return tenantTx.run(tenantId, () -> jdbc.sql("""
                        select id, level, key, name, mcp_path, project_id, owner_user_id
                        from skill_scope where lower(key) = lower(?) limit 1""")
                .param(key == null ? "" : key.trim())
                .query((rs, i) -> new ScopeDto(
                        rs.getObject(1, UUID.class),
                        ScopeLevel.valueOf(rs.getString(2)),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getObject(6, UUID.class),
                        rs.getObject(7, UUID.class)))
                .optional()
                .orElseThrow(() -> new NotFoundException("Scope not found: " + key)));
    }

    public Optional<CategoryDto> findCategoryByKey(UUID tenantId, String key) {
        if (key == null || key.isBlank()) return Optional.empty();
        return tenantTx.run(tenantId, () -> jdbc.sql("""
                        select c.id, c.key, c.label, c.owner_team_id, t.name, c.sort_order, c.chip
                        from skill_category c
                        left join team t on t.id = c.owner_team_id
                        where lower(c.key) = lower(?)""")
                .param(key.trim())
                .query((rs, i) -> new CategoryDto(
                        rs.getObject(1, UUID.class),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getObject(4, UUID.class),
                        rs.getString(5),
                        rs.getInt(6),
                        rs.getBoolean(7)))
                .optional());
    }

    public ScopeDto personalScopeOf(UUID tenantId, UUID userId) {
        return tenantTx.run(tenantId, () -> {
            AppUser user = userRepository.findById(userId)
                    .orElseThrow(() -> new NotFoundException("User not found: " + userId));
            ensurePersonalScopeInTx(tenantId, userId, user.getUsername(),
                    user.getDisplayName() != null ? user.getDisplayName() : user.getUsername());
            return jdbc.sql("""
                            select id, level, key, name, mcp_path, project_id, owner_user_id
                            from skill_scope where level = 'PERSONAL' and owner_user_id = ? limit 1""")
                    .param(userId)
                    .query((rs, i) -> new ScopeDto(
                            rs.getObject(1, UUID.class),
                            ScopeLevel.valueOf(rs.getString(2)),
                            rs.getString(3),
                            rs.getString(4),
                            rs.getString(5),
                            rs.getObject(6, UUID.class),
                            rs.getObject(7, UUID.class)))
                    .single();
        });
    }

    public String userDisplayName(UUID tenantId, UUID userId) {
        if (userId == null) return "System";
        return tenantTx.run(tenantId, () -> jdbc.sql(
                        "select coalesce(display_name, username) from app_user where id = ?")
                .param(userId).query(String.class).optional().orElse("Unknown"));
    }

    public Set<de.papplic.ccr.iam.Role> userRoles(UUID tenantId, UUID userId) {
        return tenantTx.run(tenantId, () -> {
            Set<de.papplic.ccr.iam.Role> roles = new LinkedHashSet<>();
            jdbc.sql("select role from role_binding where tenant_id = ? and user_id = ?")
                    .params(tenantId, userId)
                    .query(String.class)
                    .list()
                    .forEach(r -> {
                        try { roles.add(de.papplic.ccr.iam.Role.valueOf(r)); } catch (IllegalArgumentException ignored) {}
                    });
            userRepository.findById(userId).ifPresent(u -> {
                if (u.getAppRole() != null) {
                    try { roles.add(de.papplic.ccr.iam.Role.valueOf(u.getAppRole().name())); } catch (IllegalArgumentException ignored) {}
                }
            });
            return roles;
        });
    }

    public List<UUID> userIdsWithAnyRole(UUID tenantId, de.papplic.ccr.iam.Role... targetRoles) {
        List<String> names = java.util.Arrays.stream(targetRoles).map(Enum::name).toList();
        if (names.isEmpty()) return List.of();
        return tenantTx.run(tenantId, () -> jdbc.sql("""
                        select distinct rb.user_id from role_binding rb
                        where rb.tenant_id = :tid and rb.role = any(cast(:roles as text[]))
                        union
                        select u.id from app_user u
                        where u.tenant_id = :tid and u.app_role = any(cast(:roles as text[]))""")
                .param("tid", tenantId)
                .param("roles", names.toArray(String[]::new))
                .query(UUID.class)
                .list());
    }

    public ScopeDto companyScope(UUID tenantId) {
        return tenantTx.run(tenantId, () -> jdbc.sql("""
                        select id, level, key, name, mcp_path, project_id, owner_user_id
                        from skill_scope where level = 'COMPANY' limit 1""")
                .query((rs, i) -> new ScopeDto(
                        rs.getObject(1, UUID.class),
                        ScopeLevel.valueOf(rs.getString(2)),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getObject(6, UUID.class),
                        rs.getObject(7, UUID.class)))
                .optional()
                .orElseThrow(() -> new NotFoundException("Company scope not found")));
    }

    public List<ScopeDto> visibleScopes(TprPrincipal principal) {
        return tenantTx.run(principal, () -> {
            ensurePersonalScopeInTx(principal.tenantId(), principal.userId(), principal.username(), principal.username());
            return visibleScopesInTx(principal.userId());
        });
    }

    public Set<UUID> visibleScopeIds(UUID tenantId, UUID userId) {
        return tenantTx.run(tenantId, () -> {
            Set<UUID> ids = new LinkedHashSet<>();
            for (ScopeDto s : visibleScopesInTx(userId)) {
                ids.add(s.id());
            }
            return ids;
        });
    }

    /** Who may put content into a scope: project scopes need membership (or an admin), personal scopes their owner. */
    public void requireTargetScopeAccess(UUID tenantId, UUID userId, ScopeDto scope) {
        if (scope.level() == ScopeLevel.PROJECT && !isScopeMember(tenantId, userId, scope.id())) {
            Set<de.papplic.ccr.iam.Role> roles = userRoles(tenantId, userId);
            if (!roles.contains(de.papplic.ccr.iam.Role.ADMIN) && !roles.contains(de.papplic.ccr.iam.Role.PLATFORM_ADMIN)) {
                throw new ForbiddenException("Kein Zugriff auf Ziel-Scope: " + scope.key());
            }
        }
        if (scope.level() == ScopeLevel.PERSONAL && !userId.equals(scope.ownerUserId())) {
            throw new ForbiddenException("Fremder persönlicher Scope.");
        }
    }

    public boolean isScopeMember(UUID tenantId, UUID userId, UUID scopeId) {
        return tenantTx.run(tenantId, () -> {
            ScopeDto scope = jdbc.sql("""
                            select id, level, key, name, mcp_path, project_id, owner_user_id
                            from skill_scope where id = ?""")
                    .param(scopeId)
                    .query((rs, i) -> new ScopeDto(
                            rs.getObject(1, UUID.class),
                            ScopeLevel.valueOf(rs.getString(2)),
                            rs.getString(3),
                            rs.getString(4),
                            rs.getString(5),
                            rs.getObject(6, UUID.class),
                            rs.getObject(7, UUID.class)))
                    .optional().orElse(null);
            if (scope == null) return false;
            if (scope.level() == ScopeLevel.COMPANY) return true;
            if (scope.level() == ScopeLevel.PERSONAL) return userId.equals(scope.ownerUserId());
            return jdbc.sql("select count(*) from skill_scope_membership where scope_id = ? and user_id = ?")
                    .params(scopeId, userId).query(Integer.class).single() > 0;
        });
    }

    public boolean isScopeMaintainer(UUID tenantId, UUID userId, UUID scopeId) {
        return tenantTx.run(tenantId, () -> jdbc.sql(
                        "select count(*) from skill_scope_membership where scope_id = ? and user_id = ? and role = 'MAINTAINER'")
                .params(scopeId, userId).query(Integer.class).single() > 0);
    }

    private List<TeamDto> teamsOfUserInTx(UUID userId) {
        return jdbc.sql("""
                        select t.id, t.name, t.description,
                               (select count(*) from team_membership m2 where m2.team_id = t.id) as member_count,
                               t.created_at
                        from team t
                        join team_membership m on m.team_id = t.id
                        where m.user_id = ?
                        order by t.name""")
                .param(userId)
                .query((rs, i) -> new TeamDto(
                        rs.getObject(1, UUID.class),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getInt(4),
                        rs.getTimestamp(5).toInstant()))
                .list();
    }

    private List<ScopeDto> visibleScopesInTx(UUID userId) {
        return jdbc.sql("""
                        select s.id, s.level, s.key, s.name, s.mcp_path, s.project_id, s.owner_user_id
                        from skill_scope s
                        where s.level = 'COMPANY'
                           or (s.level = 'PERSONAL' and s.owner_user_id = :uid)
                           or exists (select 1 from skill_scope_membership m where m.scope_id = s.id and m.user_id = :uid)
                        order by case s.level when 'COMPANY' then 0 when 'PROJECT' then 1 else 2 end, s.name""")
                .param("uid", userId)
                .query((rs, i) -> new ScopeDto(
                        rs.getObject(1, UUID.class),
                        ScopeLevel.valueOf(rs.getString(2)),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getObject(6, UUID.class),
                        rs.getObject(7, UUID.class)))
                .list();
    }

    private void ensurePersonalScopeInTx(UUID tenantId, UUID userId, String username, String displayName) {
        Optional<UUID> existing = jdbc.sql("select id from skill_scope where level = 'PERSONAL' and owner_user_id = ?")
                .param(userId).query(UUID.class).optional();
        if (existing.isEmpty()) {
            String cleanKey = "u-" + username.toLowerCase().replaceAll("[^a-z0-9-]+", "-").replaceAll("^-+|-+$", "");
            if (cleanKey.length() > 50) cleanKey = cleanKey.substring(0, 50);
            jdbc.sql("""
                            insert into skill_scope (id, tenant_id, level, key, name, mcp_path, owner_user_id)
                            values (?, ?, 'PERSONAL', ?, ?, ?, ?)
                            on conflict do nothing""")
                    .params(UUID.randomUUID(), tenantId, cleanKey, "Persönlich: " + displayName,
                            "/mcp/personal/" + cleanKey, userId)
                    .update();
        }
    }
}
