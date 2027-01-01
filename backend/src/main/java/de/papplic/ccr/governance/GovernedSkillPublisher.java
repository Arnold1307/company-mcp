package de.papplic.ccr.governance;

import de.papplic.ccr.common.RuleViolationException;
import de.papplic.ccr.common.SkillName;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.governance.GovernanceModels.CreateSubmissionRequest;
import de.papplic.ccr.governance.GovernanceModels.SubmissionDto;
import de.papplic.ccr.governance.GovernanceModels.SubmissionKind;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.org.OrgModels.ScopeDto;
import de.papplic.ccr.org.OrgModels.ScopeLevel;
import de.papplic.ccr.org.OrgService;
import de.papplic.ccr.skillcatalog.SkillBundleService;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.CreateSkillRequest;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillDetailDto;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillFileInput;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillPublicationDto;
import de.papplic.ccr.skillcatalog.SkillCatalogService;
import de.papplic.ccr.skillcatalog.SkillPublisher;
import de.papplic.ccr.skillcatalog.SkillVersionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Matcher;

@Service
@RequiredArgsConstructor
@Slf4j
class GovernedSkillPublisher implements SkillPublisher {

    private static final String FIRST_VERSION = "1.0.0";

    private final SubmissionService submissions;
    private final SkillVersionService versions;
    private final SkillCatalogService catalog;
    private final SkillBundleService bundles;
    private final OrgService orgService;
    private final JdbcClient jdbc;
    private final TenantTx tenantTx;

    @Override
    public SkillPublicationDto publish(TprPrincipal principal, CreateSkillRequest request, Consumer<SkillPublicationDto> onCreated) {
        UUID tenantId = principal.tenantId();
        ScopeDto scope = request.scopeId() != null
                ? orgService.getScope(tenantId, request.scopeId())
                : orgService.companyScope(tenantId);
        orgService.getCategory(tenantId, request.categoryId());

        if (scope.level() == ScopeLevel.PERSONAL) {
            SkillDetailDto skill = versions.createPersonalSkill(principal, request);
            SkillPublicationDto published = SkillPublicationDto.published(skill.id(), skill.name());
            onCreated.accept(published);
            return published;
        }

        String slug = SkillName.of(request.name().trim()).value();
        Map<String, String> files = submissionFiles(slug, request);
        SkillPublicationDto draft = tenantTx.run(principal, () -> {
            requireNameIsFree(tenantId, slug, scope.id());
            SubmissionDto created = submissions.create(principal, new CreateSubmissionRequest(
                    SubmissionKind.NEW, slug, scope.id(), request.categoryId(), null, FIRST_VERSION, files));
            SkillPublicationDto result = toResult(created);
            onCreated.accept(result);
            return result;
        });

        // Outside the transaction: submitting starts the checks, which write in transactions of their own.
        try {
            return toResult(submissions.submit(principal, draft.submissionId()));
        } catch (RuntimeException e) {
            log.warn("Submission {} stays a draft, submitting failed: {}", draft.submissionKey(), e.getMessage());
            return toResult(submissions.getDto(tenantId, draft.submissionId()));
        }
    }

    private void requireNameIsFree(UUID tenantId, String slug, UUID scopeId) {
        if (catalog.findSkill(tenantId, slug, scopeId).isPresent()) {
            throw new RuleViolationException("Auf dieser Ebene gibt es bereits einen Skill \"" + slug + "\".");
        }
        jdbc.sql("""
                        select key from submission
                        where skill_name = ? and target_scope_id = ? and kind = 'NEW'
                          and state not in ('MERGED', 'REJECTED', 'WITHDRAWN')
                        limit 1""")
                .params(slug, scopeId).query(String.class).optional()
                .ifPresent(key -> {
                    throw new RuleViolationException("Für \"" + slug + "\" läuft bereits die Einreichung " + key + ".");
                });
    }

    private Map<String, String> submissionFiles(String slug, CreateSkillRequest request) {
        Map<String, String> companions = new LinkedHashMap<>();
        if (request.files() != null) {
            for (SkillFileInput f : request.files()) {
                bundles.validateFileName(f.fileName());
                companions.put(f.fileName(), f.fileContent());
            }
        }
        Map<String, String> files = new LinkedHashMap<>(
                bundles.createBundle(slug, request.description(), request.contentMarkdown(), companions).files());
        files.computeIfPresent("SKILL.md", (path, content) -> withTitle(content, request.title()));
        files.putIfAbsent("CHANGELOG.md", "# Changelog\n\n## " + FIRST_VERSION + "\n- Erste Version\n");
        return files;
    }

    /** The release reads the title from the frontmatter, so a title given in the form has to be written there. */
    private static String withTitle(String skillMd, String title) {
        if (title == null || title.isBlank() || SkillFrontmatter.parse(skillMd).containsKey("title")) {
            return skillMd;
        }
        String safe = title.trim().replaceAll("\\s+", " ").replace("\\", "\\\\").replace("\"", "\\\"");
        return skillMd.replaceFirst("^---\n", Matcher.quoteReplacement("---\ntitle: \"" + safe + "\"\n"));
    }

    private static SkillPublicationDto toResult(SubmissionDto s) {
        return new SkillPublicationDto(s.skillName(), false, null, s.id(), s.key(), s.state().name());
    }
}
