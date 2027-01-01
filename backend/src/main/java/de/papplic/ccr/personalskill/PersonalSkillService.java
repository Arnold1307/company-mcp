package de.papplic.ccr.personalskill;

import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.iam.exception.ForbiddenException;
import de.papplic.ccr.org.OrgModels.CategoryDto;
import de.papplic.ccr.org.OrgService;
import de.papplic.ccr.personalskill.PersonalSkillModels.*;
import de.papplic.ccr.skillcatalog.SkillBundleService;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.CreateSkillRequest;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillPublicationDto;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillRef;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.VersionRef;
import de.papplic.ccr.skillcatalog.SkillCatalogService;
import de.papplic.ccr.skillcatalog.SkillPublisher;
import de.papplic.ccr.skillcatalog.SkillVersionService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
public class PersonalSkillService {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final OrgService orgService;
    private final SkillCatalogService catalogService;
    private final SkillVersionService versionService;
    private final SkillPublisher skillPublisher;
    private final SkillBundleService bundleService;
    private final RBACAuthorizer rbac;
    private final Clock clock;

    private record SkillRow(
            UUID id, UUID userId, String name, String description, String triggerContext,
            String contentMarkdown, Integer activeVersionNumber, String publishedCategoryName,
            UUID publishedCategoryId, String publishedSkillSlug, Instant createdAt, Instant updatedAt,
            UUID submissionId
    ) {}

    private record VersionRow(
            UUID id, UUID personalSkillId, int versionNumber, String name, String description,
            String triggerContext, String contentMarkdown, Instant createdAt
    ) {}

    public PersonalSkillResponse save(TprPrincipal principal, SavePersonalSkillRequest req) {
        UUID tenantId = principal.tenantId();
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now(clock));
        tenantTx.runVoid(principal, () -> {
            jdbc.sql("""
                            insert into personal_skill (
                                id, tenant_id, user_id, name, description, trigger_context, content_markdown,
                                active_version_number, created_at, updated_at)
                            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                    .params(id, tenantId, principal.userId(), req.name().trim(), req.description().trim(),
                            req.triggerContext(), req.contentMarkdown(), 1, now, now)
                    .update();
            jdbc.sql("""
                            insert into personal_skill_version (
                                id, tenant_id, personal_skill_id, version_number, name, description,
                                trigger_context, content_markdown, created_at)
                            values (?, ?, ?, 1, ?, ?, ?, ?, ?)""")
                    .params(UUID.randomUUID(), tenantId, id, req.name().trim(), req.description().trim(),
                            req.triggerContext(), req.contentMarkdown(), now)
                    .update();
        });
        return getById(principal, id);
    }

    public List<PersonalSkillResponse> listMine(TprPrincipal principal) {
        return tenantTx.run(principal, () -> {
            List<SkillRow> rows = jdbc.sql("""
                            select id, user_id, name, description, trigger_context, content_markdown,
                                   active_version_number, published_category_name, published_category_id,
                                   published_skill_slug, created_at, updated_at, submission_id
                            from personal_skill
                            where user_id = ?
                            order by updated_at desc""")
                    .param(principal.userId()).query(this::mapSkillRow).list();
            return rows.stream().map(this::toResponseInTx).toList();
        });
    }

    public PersonalSkillResponse getById(TprPrincipal principal, UUID id) {
        return tenantTx.run(principal, () -> toResponseInTx(findOwnedInTx(principal.userId(), id)));
    }

    public PersonalSkillResponse update(TprPrincipal principal, UUID id, SavePersonalSkillRequest req) {
        Timestamp now = Timestamp.from(Instant.now(clock));
        return tenantTx.run(principal, () -> {
            findOwnedInTx(principal.userId(), id);
            int nextVersion = jdbc.sql(
                            "select coalesce(max(version_number), 0) + 1 from personal_skill_version where personal_skill_id = ?")
                    .param(id).query(Integer.class).single();
            jdbc.sql("""
                            insert into personal_skill_version (
                                id, tenant_id, personal_skill_id, version_number, name, description,
                                trigger_context, content_markdown, created_at)
                            values (?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                    .params(UUID.randomUUID(), principal.tenantId(), id, nextVersion,
                            req.name().trim(), req.description().trim(), req.triggerContext(),
                            req.contentMarkdown(), now)
                    .update();
            jdbc.sql("""
                            update personal_skill
                            set name = ?, description = ?, trigger_context = ?, content_markdown = ?,
                                active_version_number = null, updated_at = ?
                            where id = ? and user_id = ?""")
                    .params(req.name().trim(), req.description().trim(), req.triggerContext(),
                            req.contentMarkdown(), now, id, principal.userId())
                    .update();
            return toResponseInTx(findOwnedInTx(principal.userId(), id));
        });
    }

    public List<PersonalSkillVersionResponse> listVersions(TprPrincipal principal, UUID id) {
        return tenantTx.run(principal, () -> {
            SkillRow skill = findOwnedInTx(principal.userId(), id);
            List<VersionRow> versions = jdbc.sql("""
                            select id, personal_skill_id, version_number, name, description,
                                   trigger_context, content_markdown, created_at
                            from personal_skill_version
                            where personal_skill_id = ?
                            order by version_number desc""")
                    .param(id).query(this::mapVersionRow).list();
            int latest = versions.isEmpty() ? 1 : versions.getFirst().versionNumber();
            int active = skill.activeVersionNumber() != null ? skill.activeVersionNumber() : latest;
            return versions.stream()
                    .map(v -> new PersonalSkillVersionResponse(
                            v.id(), v.personalSkillId(), v.versionNumber(), v.name(), v.description(),
                            v.triggerContext(), v.contentMarkdown(),
                            v.versionNumber() == active, v.versionNumber() == latest, v.createdAt()))
                    .toList();
        });
    }

    public PersonalSkillResponse activateVersion(TprPrincipal principal, UUID id, Integer versionNumber) {
        Timestamp now = Timestamp.from(Instant.now(clock));
        return tenantTx.run(principal, () -> {
            findOwnedInTx(principal.userId(), id);
            VersionRow selected;
            Integer activeField;
            if (versionNumber == null || versionNumber <= 0) {
                selected = jdbc.sql("""
                                select id, personal_skill_id, version_number, name, description,
                                       trigger_context, content_markdown, created_at
                                from personal_skill_version where personal_skill_id = ?
                                order by version_number desc limit 1""")
                        .param(id).query(this::mapVersionRow).optional()
                        .orElseThrow(() -> new BadInputException("Personal skill has no versions"));
                activeField = null;
            } else {
                selected = jdbc.sql("""
                                select id, personal_skill_id, version_number, name, description,
                                       trigger_context, content_markdown, created_at
                                from personal_skill_version where personal_skill_id = ? and version_number = ?""")
                        .params(id, versionNumber).query(this::mapVersionRow).optional()
                        .orElseThrow(() -> new BadInputException("Version " + versionNumber + " does not exist"));
                activeField = selected.versionNumber();
            }
            jdbc.sql("""
                            update personal_skill
                            set name = ?, description = ?, trigger_context = ?, content_markdown = ?,
                                active_version_number = ?, updated_at = ?
                            where id = ? and user_id = ?""")
                    .params(selected.name(), selected.description(), selected.triggerContext(),
                            selected.contentMarkdown(), activeField, now, id, principal.userId())
                    .update();
            return toResponseInTx(findOwnedInTx(principal.userId(), id));
        });
    }

    public void delete(TprPrincipal principal, UUID id) {
        tenantTx.runVoid(principal, () -> {
            findOwnedInTx(principal.userId(), id);
            jdbc.sql("delete from personal_skill where id = ? and user_id = ?")
                    .params(id, principal.userId()).update();
        });
    }

    public PersonalSkillResponse publishToTeam(TprPrincipal principal, UUID id, PublishToTeamRequest req) {
        CategoryDto category = orgService.getCategory(principal.tenantId(), req.categoryId());
        boolean hasGovernanceRole = rbac.hasRole(principal, Role.EDITOR, Role.CURATOR, Role.ADMIN, Role.PLATFORM_ADMIN);
        boolean isTeamMember = category.ownerTeamId() != null
                && orgService.isTeamMember(principal.tenantId(), principal.userId(), category.ownerTeamId());
        if (!hasGovernanceRole && !isTeamMember) {
            throw new ForbiddenException("Keine Berechtigung zum Veröffentlichen in dieser Kategorie.");
        }

        PersonalSkillResponse personal = getById(principal, id);
        skillPublisher.publish(principal, new CreateSkillRequest(
                req.categoryId(), req.scopeId(), req.slug(), req.title(), req.description(),
                personal.contentMarkdown(), List.of()),
                created -> linkPublication(principal, id, category, created));
        return getById(principal, id);
    }

    /** Published at once: link to the skill. Otherwise link to the submission until it is released. */
    private void linkPublication(TprPrincipal principal, UUID id, CategoryDto category, SkillPublicationDto created) {
        Timestamp now = Timestamp.from(Instant.now(clock));
        tenantTx.runVoid(principal, () -> {
            if (created.published()) {
                jdbc.sql("""
                                update personal_skill
                                set published_category_name = ?, published_category_id = ?,
                                    published_skill_slug = ?, submission_id = null, updated_at = ?
                                where id = ? and user_id = ?""")
                        .params(category.label(), category.id(), created.name(), now, id, principal.userId())
                        .update();
            } else {
                jdbc.sql("update personal_skill set submission_id = ?, updated_at = ? where id = ? and user_id = ?")
                        .params(created.submissionId(), now, id, principal.userId())
                        .update();
            }
        });
    }

    public PersonalSkillResponse forkFromCatalog(TprPrincipal principal, UUID skillId) {
        SkillRef skill = catalogService.getSkill(principal.tenantId(), skillId);
        if (!orgService.visibleScopeIds(principal.tenantId(), principal.userId()).contains(skill.scopeId())) {
            throw new ForbiddenException("Kein Zugriff auf diesen Skill.");
        }
        VersionRef ver = versionService.latestPublished(principal.tenantId(), skill.id(), true)
                .orElseThrow(() -> new NotFoundException("Keine veröffentlichte Version gefunden."));
        String forkedName = (ver.title() != null && !ver.title().isBlank() ? ver.title() : skill.name()) + " (Fork)";
        String desc = (ver.description() != null && ver.description().length() >= 10)
                ? ver.description()
                : "Geforkter Skill auf Basis von " + skill.name();
        return save(principal, new SavePersonalSkillRequest(forkedName, desc, skill.name(), ver.contentMarkdown()));
    }

    public PersonalSkillResponse markAsPublished(TprPrincipal principal, UUID id, String categoryName, UUID categoryId, String skillSlug) {
        if (skillSlug == null || skillSlug.isBlank()) {
            throw new BadInputException("Published skill slug is required");
        }
        SkillRef target = catalogService.resolveVisibleOrThrow(principal, skillSlug.trim(), null);
        CategoryDto category = orgService.getCategory(principal.tenantId(), target.categoryId());
        if (categoryId != null && !categoryId.equals(category.id())) {
            throw new BadInputException("Category does not match published skill");
        }
        return tenantTx.run(principal, () -> {
            findOwnedInTx(principal.userId(), id);
            jdbc.sql("""
                            update personal_skill
                            set published_category_name = ?, published_category_id = ?,
                                published_skill_slug = ?, updated_at = ?
                            where id = ? and user_id = ?""")
                    .params(category.label(), category.id(), target.name(),
                            Timestamp.from(Instant.now(clock)), id, principal.userId())
                    .update();
            return toResponseInTx(findOwnedInTx(principal.userId(), id));
        });
    }

    public PersonalSkillResponse unpublishLink(TprPrincipal principal, UUID id) {
        return tenantTx.run(principal, () -> {
            findOwnedInTx(principal.userId(), id);
            jdbc.sql("""
                            update personal_skill
                            set published_category_name = null, published_category_id = null,
                                published_skill_slug = null, updated_at = ?
                            where id = ? and user_id = ?""")
                    .params(Timestamp.from(Instant.now(clock)), id, principal.userId())
                    .update();
            return toResponseInTx(findOwnedInTx(principal.userId(), id));
        });
    }

    public byte[] exportSkillZip(TprPrincipal principal, UUID id) {
        PersonalSkillResponse res = getById(principal, id);
        String slug = res.name() != null
                ? res.name().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]+", "-").replaceAll("^-|-$", "")
                : "skill-" + id;
        if (slug.isBlank()) slug = "personal-skill";
        var bundle = bundleService.createBundle(
                slug,
                res.description() != null ? res.description() : res.name(),
                res.contentMarkdown() != null ? res.contentMarkdown() : "",
                Map.of());
        return bundleService.createZip(bundle);
    }

    private SkillRow findOwnedInTx(UUID userId, UUID id) {
        return jdbc.sql("""
                        select id, user_id, name, description, trigger_context, content_markdown,
                               active_version_number, published_category_name, published_category_id,
                               published_skill_slug, created_at, updated_at, submission_id
                        from personal_skill where id = ? and user_id = ?""")
                .params(id, userId).query(this::mapSkillRow).optional()
                .orElseThrow(() -> new ForbiddenException("Personal skill not found or not owned by you"));
    }

    private PersonalSkillResponse toResponseInTx(SkillRow s) {
        int latestVersion = jdbc.sql(
                        "select coalesce(max(version_number), 1) from personal_skill_version where personal_skill_id = ?")
                .param(s.id()).query(Integer.class).single();
        int activeVersion = s.activeVersionNumber() != null ? s.activeVersionNumber() : latestVersion;

        String name = s.name();
        String desc = s.description();
        String trigger = s.triggerContext();
        String content = s.contentMarkdown();
        if (s.activeVersionNumber() != null) {
            Optional<VersionRow> activeOpt = jdbc.sql("""
                            select id, personal_skill_id, version_number, name, description,
                                   trigger_context, content_markdown, created_at
                            from personal_skill_version where personal_skill_id = ? and version_number = ?""")
                    .params(s.id(), s.activeVersionNumber()).query(this::mapVersionRow).optional();
            if (activeOpt.isPresent()) {
                VersionRow v = activeOpt.get();
                name = v.name();
                desc = v.description();
                trigger = v.triggerContext();
                content = v.contentMarkdown();
            }
        }
        return new PersonalSkillResponse(
                s.id(), name, desc, trigger, content,
                s.publishedCategoryName(), s.publishedCategoryId(), s.publishedSkillSlug(), s.submissionId(),
                activeVersion, s.activeVersionNumber(), latestVersion,
                s.createdAt(), s.updatedAt());
    }

    private SkillRow mapSkillRow(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new SkillRow(
                rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class),
                rs.getString(3),
                rs.getString(4),
                rs.getString(5),
                rs.getString(6),
                rs.getObject(7, Integer.class),
                rs.getString(8),
                rs.getObject(9, UUID.class),
                rs.getString(10),
                rs.getTimestamp(11).toInstant(),
                rs.getTimestamp(12).toInstant(),
                rs.getObject(13, UUID.class)
        );
    }

    private VersionRow mapVersionRow(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new VersionRow(
                rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class),
                rs.getInt(3),
                rs.getString(4),
                rs.getString(5),
                rs.getString(6),
                rs.getString(7),
                rs.getTimestamp(8).toInstant()
        );
    }
}
