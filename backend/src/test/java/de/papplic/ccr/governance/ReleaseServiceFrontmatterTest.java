package de.papplic.ccr.governance;

import de.papplic.ccr.catalog.CatalogSyncService;
import de.papplic.ccr.catalog.VersionService;
import de.papplic.ccr.common.BadInputException;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.governance.GovernanceModels.SubmissionKind;
import de.papplic.ccr.governance.GovernanceModels.SubmissionState;
import de.papplic.ccr.governance.GovernanceModels.SubmissionView;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.org.OrgService;
import de.papplic.ccr.skillcatalog.SkillCatalogService;
import de.papplic.ccr.skillcatalog.SkillVersionService;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Verifies strict YAML frontmatter parsing in {@link ReleaseService}: broken, unclosed, or
 * non-mapping frontmatter blocks a release with {@link BadInputException} ({@code FRONTMATTER_INVALID}).
 */
class ReleaseServiceFrontmatterTest {

    @Test
    void wellFormedFrontmatterIsParsed() {
        Map<String, Object> meta = ReleaseService.parseFrontmatter("---\nname: demo\nversion: 1.0.0\n---\n# Body");

        assertThat(meta).containsEntry("name", "demo").containsEntry("version", "1.0.0");
    }

    @Test
    void brokenYamlThrowsBadInput() {
        assertThatThrownBy(() -> ReleaseService.parseFrontmatter("---\nname: [unclosed\n---\n# Body"))
                .isInstanceOf(BadInputException.class)
                .satisfies(e -> assertThat(((BadInputException) e).code()).isEqualTo("FRONTMATTER_INVALID"))
                .hasMessageContaining("YAML-Frontmatter");
    }

    @Test
    void frontmatterThatIsNotAMappingThrowsBadInput() {
        assertThatThrownBy(() -> ReleaseService.parseFrontmatter("---\njust a string\n---\n# Body"))
                .isInstanceOf(BadInputException.class)
                .satisfies(e -> assertThat(((BadInputException) e).code()).isEqualTo("FRONTMATTER_INVALID"))
                .hasMessageContaining("Schlüssel-Wert-Objekt");
    }

    @Test
    void unclosedFrontmatterThrowsBadInput() {
        assertThatThrownBy(() -> ReleaseService.parseFrontmatter("---\nname: demo\n# Missing closing fence"))
                .isInstanceOf(BadInputException.class)
                .satisfies(e -> assertThat(((BadInputException) e).code()).isEqualTo("FRONTMATTER_INVALID"))
                .hasMessageContaining("nicht abgeschlossen");
    }

    @Test
    void emptyFrontmatterReturnsEmptyMap() {
        assertThat(ReleaseService.parseFrontmatter("---\n---\n# Body")).isEmpty();
    }

    @Test
    void contentWithoutFrontmatterReturnsEmptyMap() {
        assertThat(ReleaseService.parseFrontmatter("# Just markdown")).isEmpty();
        assertThat(ReleaseService.parseFrontmatter(null)).isEmpty();
    }

    @Test
    void publishSubmissionRejectsBrokenFrontmatterBeforeSideEffects() {
        SubmissionService submissions = mock(SubmissionService.class);
        SkillCatalogService catalogService = mock(SkillCatalogService.class);
        InternalBundleStore bundleStore = mock(InternalBundleStore.class);
        EvalAttestationGate evalGate = mock(EvalAttestationGate.class);
        RBACAuthorizer rbac = mock(RBACAuthorizer.class);

        ReleaseService releaseService = new ReleaseService(
                submissions,
                catalogService,
                mock(SkillVersionService.class),
                mock(CatalogSyncService.class),
                mock(VersionService.class),
                mock(OrgService.class),
                bundleStore,
                evalGate,
                rbac,
                mock(JdbcClient.class),
                mock(TenantTx.class),
                mock(ApplicationEventPublisher.class),
                Clock.systemUTC());

        UUID tenantId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID submissionId = UUID.randomUUID();
        TprPrincipal principal = new TprPrincipal(userId, tenantId, "curator", List.of(), Map.of());
        SubmissionView sub = new SubmissionView(
                submissionId, tenantId, "SUB-999", SubmissionKind.NEW, "broken-skill",
                UUID.randomUUID(), UUID.randomUUID(), null, "1.0.0", SubmissionState.APPROVED,
                userId, Instant.now(), Instant.now(), Instant.now(),
                null, null, null, null, null,
                Map.of("SKILL.md", "---\nname: [broken\n---\n# Body"));
        when(submissions.get(tenantId, submissionId)).thenReturn(sub);

        assertThatThrownBy(() -> releaseService.publishSubmission(principal, submissionId))
                .isInstanceOf(BadInputException.class)
                .satisfies(e -> assertThat(((BadInputException) e).code()).isEqualTo("FRONTMATTER_INVALID"));

        verifyNoInteractions(bundleStore, catalogService);
    }
}
