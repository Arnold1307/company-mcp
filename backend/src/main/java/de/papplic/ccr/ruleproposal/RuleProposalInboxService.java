package de.papplic.ccr.ruleproposal;

import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.common.ConflictException;
import de.papplic.ccr.common.NotFoundException;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.iam.exception.ForbiddenException;
import de.papplic.ccr.org.OrgModels.CategoryDto;
import de.papplic.ccr.org.OrgService;
import de.papplic.ccr.ruleproposal.RuleProposalModels.*;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.CreateSkillRequest;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillPublicationDto;
import de.papplic.ccr.skillcatalog.SkillPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
public class RuleProposalInboxService {

    private final JdbcClient jdbc;
    private final TenantTx tenantTx;
    private final OrgService orgService;
    private final SkillPublisher skillPublisher;
    private final RBACAuthorizer rbac;
    private final Clock clock;

    public List<RuleProposalResponse> list(UUID tenantId, String state) {
        return tenantTx.run(tenantId, () -> {
            if (state != null && !state.isBlank()) {
                return jdbc.sql(SELECT_SQL + " where rp.state = ? order by rp.updated_at desc")
                        .param(state.trim().toUpperCase(Locale.ROOT))
                        .query(this::mapRow)
                        .list();
            }
            return jdbc.sql(SELECT_SQL + " order by rp.updated_at desc")
                    .query(this::mapRow)
                    .list();
        });
    }

    public RuleProposalResponse get(UUID tenantId, UUID id) {
        return tenantTx.run(tenantId, () -> findByIdInTx(id));
    }

    public List<RuleProposalResponse> ingest(UUID tenantId, RuleProposalsPayload payload) {
        if (payload == null) {
            return List.of();
        }
        List<RuleProposalDto> items = payload.resolveProposals();
        if (items.isEmpty() && payload.title() != null && payload.contentMarkdown() != null) {
            return List.of(upsertDirectProposal(tenantId, payload));
        }
        if (items.isEmpty()) {
            return List.of();
        }

        UUID defaultTeamId = resolveDefaultTeamId(tenantId, payload.targetTeamId());
        UUID defaultCategoryId = resolveDefaultCategoryId(tenantId, payload.targetCategoryId());
        String sourceSystem = (payload.sourceSystem() != null && !payload.sourceSystem().isBlank())
                ? payload.sourceSystem().trim() : "sdlc-analyzer";

        List<RuleProposalResponse> out = new ArrayList<>();
        for (RuleProposalDto p : items) {
            String ruleId = (p.rule_id() != null && !p.rule_id().isBlank())
                    ? p.rule_id().trim()
                    : "rule-" + UUID.randomUUID().toString().substring(0, 8);
            String title = (p.title() != null && !p.title().isBlank())
                    ? p.title().trim()
                    : "Review recurring finding pattern: " + ruleId;
            String summary = (p.summary() != null && !p.summary().isBlank()) ? p.summary().trim() : title;
            String slug = sanitizeSlug("rule-" + ruleId);
            int occurrences = p.occurrence_count() != null ? p.occurrence_count() : 1;
            String markdown = buildProposalMarkdown(slug, ruleId, title, summary, occurrences, p.distinct_project_count(), p.examples());
            out.add(upsertProposal(tenantId, sourceSystem, ruleId, defaultTeamId, defaultCategoryId, title, summary, markdown, slug));
        }
        return out;
    }

    public SkillPublicationDto accept(TprPrincipal principal, UUID proposalId, AcceptProposalRequest req) {
        UUID tenantId = principal.tenantId();
        RuleProposalResponse proposal = tenantTx.run(principal, () -> {
            RuleProposalResponse row = findByIdInTx(proposalId);
            requireProposalAccess(principal, row.targetTeamId());
            if (!"OPEN".equals(row.state())) {
                throw new ConflictException("Regelvorschlag wurde bereits bearbeitet (" + row.state() + ").");
            }
            if (req != null && req.expectedVersion() != null && req.expectedVersion() != row.version()) {
                throw new ConflictException("Regelvorschlag wurde zwischenzeitlich geändert (Version-Konflikt).");
            }
            return row;
        });

        UUID categoryId = (req != null && req.categoryId() != null)
                ? req.categoryId()
                : (proposal.targetCategoryId() != null
                ? proposal.targetCategoryId()
                : resolveDefaultCategoryId(tenantId, null));
        String slug = (req != null && req.slug() != null && !req.slug().isBlank())
                ? sanitizeSlug(req.slug())
                : sanitizeSlug(proposal.suggestedSlug() != null ? proposal.suggestedSlug() : proposal.title());
        String title = (req != null && req.title() != null && !req.title().isBlank())
                ? req.title().trim() : proposal.title();
        String description = (req != null && req.description() != null && !req.description().isBlank())
                ? req.description().trim() : (proposal.description() != null ? proposal.description() : title);
        UUID scopeId = req != null ? req.scopeId() : null;

        return skillPublisher.publish(principal, new CreateSkillRequest(
                categoryId, scopeId, slug, title, description, proposal.contentMarkdown(), List.of()),
                created -> markAccepted(principal, proposal, created));
    }

    private void markAccepted(TprPrincipal principal, RuleProposalResponse proposal, SkillPublicationDto created) {
        tenantTx.runVoid(principal, () -> {
            int updated = jdbc.sql("""
                            update rule_proposal
                            set state = 'ACCEPTED', accepted_skill_id = ?, accepted_submission_id = ?, updated_at = ?, version = version + 1
                            where id = ? and version = ? and state = 'OPEN'""")
                    .params(created.skillId(), created.submissionId(), Timestamp.from(Instant.now(clock)),
                            proposal.id(), proposal.version())
                    .update();
            if (updated == 0) {
                throw new ConflictException("Regelvorschlag wurde parallel bereits übernommen.");
            }
        });
    }

    public RuleProposalResponse dismiss(TprPrincipal principal, UUID proposalId, DismissProposalRequest req) {
        if (req == null || req.reason() == null || req.reason().isBlank()) {
            throw new BadInputException("Bitte gib einen Ablehnungsgrund an.");
        }
        return tenantTx.run(principal, () -> {
            RuleProposalResponse row = findByIdInTx(proposalId);
            requireProposalAccess(principal, row.targetTeamId());
            if (!"OPEN".equals(row.state())) {
                throw new ConflictException("Regelvorschlag wurde bereits bearbeitet (" + row.state() + ").");
            }
            if (req.expectedVersion() != null && req.expectedVersion() != row.version()) {
                throw new ConflictException("Regelvorschlag wurde zwischenzeitlich geändert (Version-Konflikt).");
            }
            int updated = jdbc.sql("""
                            update rule_proposal
                            set state = 'DISMISSED', dismissed_reason = ?, updated_at = ?, version = version + 1
                            where id = ? and version = ? and state = 'OPEN'""")
                    .params(req.reason().trim(), Timestamp.from(Instant.now(clock)), proposalId, row.version())
                    .update();
            if (updated == 0) {
                throw new ConflictException("Regelvorschlag wurde parallel bereits geändert.");
            }
            return findByIdInTx(proposalId);
        });
    }

    private RuleProposalResponse upsertDirectProposal(UUID tenantId, RuleProposalsPayload p) {
        UUID teamId = resolveDefaultTeamId(tenantId, p.targetTeamId());
        UUID categoryId = resolveDefaultCategoryId(tenantId, p.targetCategoryId());
        String sourceSystem = (p.sourceSystem() != null && !p.sourceSystem().isBlank()) ? p.sourceSystem().trim() : "manual";
        String sourceId = (p.sourceId() != null && !p.sourceId().isBlank()) ? p.sourceId().trim() : UUID.randomUUID().toString();
        String slug = sanitizeSlug(p.suggestedSlug() != null ? p.suggestedSlug() : p.title());
        return upsertProposal(tenantId, sourceSystem, sourceId, teamId, categoryId,
                p.title().trim(), p.summary(), p.contentMarkdown(), slug);
    }

    private RuleProposalResponse upsertProposal(
            UUID tenantId, String sourceSystem, String sourceId, UUID teamId, UUID categoryId,
            String title, String description, String contentMarkdown, String suggestedSlug
    ) {
        String hash = sha256(title + "\n" + (description == null ? "" : description) + "\n" + contentMarkdown);
        Timestamp now = Timestamp.from(Instant.now(clock));
        return tenantTx.run(tenantId, () -> {
            Optional<RuleProposalResponse> existing = jdbc.sql(
                            SELECT_SQL + " where rp.source_system = ? and rp.source_id = ?")
                    .params(sourceSystem, sourceId)
                    .query(this::mapRow)
                    .optional();
            if (existing.isPresent()) {
                RuleProposalResponse cur = existing.get();
                if ("OPEN".equals(cur.state())) {
                    jdbc.sql("""
                                    update rule_proposal
                                    set payload_hash = ?, target_team_id = ?, target_category_id = ?,
                                        title = ?, description = ?, content_markdown = ?, suggested_slug = ?,
                                        updated_at = ?, version = version + 1
                                    where id = ?""")
                            .params(hash, teamId, categoryId, title, description, contentMarkdown, suggestedSlug, now, cur.id())
                            .update();
                }
                return findByIdInTx(cur.id());
            }

            UUID id = UUID.randomUUID();
            jdbc.sql("""
                            insert into rule_proposal (
                                id, tenant_id, source_system, source_id, payload_hash,
                                target_team_id, target_category_id, title, description,
                                content_markdown, suggested_slug, state, created_at, updated_at)
                            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'OPEN', ?, ?)""")
                    .params(id, tenantId, sourceSystem, sourceId, hash, teamId, categoryId,
                            title, description, contentMarkdown, suggestedSlug, now, now)
                    .update();
            return findByIdInTx(id);
        });
    }

    private void requireProposalAccess(TprPrincipal principal, UUID targetTeamId) {
        boolean roleOk = rbac.hasRole(principal, Role.ADMIN, Role.PLATFORM_ADMIN, Role.CURATOR, Role.REVIEWER);
        boolean teamOk = targetTeamId != null && orgService.isTeamMember(principal.tenantId(), principal.userId(), targetTeamId);
        if (!roleOk && !teamOk) {
            throw new ForbiddenException("Keine Berechtigung zur Bearbeitung dieses Regelvorschlags.");
        }
    }

    private UUID resolveDefaultTeamId(UUID tenantId, UUID preferred) {
        if (preferred != null) return preferred;
        return orgService.listTeams(tenantId).stream()
                .findFirst()
                .map(t -> t.id())
                .orElseThrow(() -> new BadInputException("Kein Team für Regelvorschlag konfiguriert."));
    }

    private UUID resolveDefaultCategoryId(UUID tenantId, UUID preferred) {
        if (preferred != null) return preferred;
        List<CategoryDto> cats = orgService.listCategories(tenantId);
        return cats.stream()
                .filter(c -> c.key().contains("review") || c.key().contains("backend") || c.key().contains("security"))
                .findFirst()
                .or(() -> cats.stream().findFirst())
                .map(CategoryDto::id)
                .orElseThrow(() -> new BadInputException("Keine Kategorie für Regelvorschlag konfiguriert."));
    }

    private RuleProposalResponse findByIdInTx(UUID id) {
        return jdbc.sql(SELECT_SQL + " where rp.id = ?")
                .param(id).query(this::mapRow).optional()
                .orElseThrow(() -> new NotFoundException("Regelvorschlag nicht gefunden: " + id));
    }

    private static final String SELECT_SQL = """
            select rp.id, rp.source_system, rp.source_id, rp.target_team_id, t.name,
                   rp.target_category_id, rp.title, rp.description, rp.content_markdown,
                   rp.suggested_slug, rp.state, rp.dismissed_reason, rp.accepted_skill_id,
                   rp.version, rp.created_at, rp.updated_at, rp.accepted_submission_id
            from rule_proposal rp
            left join team t on t.id = rp.target_team_id
            """;

    private RuleProposalResponse mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new RuleProposalResponse(
                rs.getObject(1, UUID.class),
                rs.getString(2),
                rs.getString(3),
                rs.getObject(4, UUID.class),
                rs.getString(5),
                rs.getObject(6, UUID.class),
                rs.getString(7),
                rs.getString(8),
                rs.getString(9),
                rs.getString(10),
                rs.getString(11),
                rs.getString(12),
                rs.getObject(13, UUID.class),
                rs.getObject(17, UUID.class),
                rs.getLong(14),
                rs.getTimestamp(15).toInstant(),
                rs.getTimestamp(16).toInstant()
        );
    }

    private static String sanitizeSlug(String raw) {
        String s = (raw == null ? "rule-proposal" : raw).toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9-]+", "-")
                .replaceAll("^-+|-+$", "");
        if (s.length() < 3) s = "rule-" + (s.isEmpty() ? "proposal" : s);
        if (s.length() > 60) s = s.substring(0, 60).replaceAll("-+$", "");
        return s;
    }

    private static String buildProposalMarkdown(
            String slug, String ruleId, String title, String summary,
            int occurrences, Integer distinctProjects, List<RuleProposalExampleDto> examples
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("---\nname: ").append(slug)
                .append("\ndescription: \"").append(summary.replace("\"", "\\\"")).append("\"\n---\n\n");
        sb.append("# ").append(title).append("\n\n");
        sb.append("**Regel-ID:** `").append(ruleId).append("` | **Vorkommen:** ").append(occurrences);
        if (distinctProjects != null) sb.append(" in ").append(distinctProjects).append(" Projekten");
        sb.append("\n\n## Zusammenfassung\n").append(summary).append("\n\n");
        if (examples != null && !examples.isEmpty()) {
            sb.append("## Beispiele aus Reviews\n");
            for (RuleProposalExampleDto ex : examples) {
                sb.append("- **").append(ex.project() != null ? ex.project() : "Projekt").append("** (")
                        .append(ex.severity() != null ? ex.severity() : "INFO").append("): ")
                        .append(ex.title() != null ? ex.title() : ex.finding_id()).append("\n");
            }
        }
        return sb.toString();
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
