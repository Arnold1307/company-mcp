package de.papplic.ccr.governance;

import de.papplic.ccr.governance.GovernanceModels.*;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.org.OrgModels.ScopeDto;
import de.papplic.ccr.org.OrgModels.ScopeLevel;
import de.papplic.ccr.org.OrgService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

class ConsolidatedDomainUnitTest {

    @Test
    void qualityScoreCalculatorComputesTrafficLightsAndPenalties() {
        QualityScoreCalculator calc = new QualityScoreCalculator();

        QualityScore green = calc.calculate(List.of());
        assertThat(green.score()).isEqualTo(100);
        assertThat(green.light()).isEqualTo(TrafficLight.GREEN);
        assertThat(green.blockingCount()).isZero();

        QualityScore yellow = calc.calculate(List.of(
                finding(FindingSeverity.HIGH, false),
                finding(FindingSeverity.MEDIUM, false)
        ));
        assertThat(yellow.score()).isEqualTo(70);
        assertThat(yellow.light()).isEqualTo(TrafficLight.YELLOW);

        QualityScore redByBlocking = calc.calculate(List.of(finding(FindingSeverity.LOW, true)));
        assertThat(redByBlocking.score()).isEqualTo(95);
        assertThat(redByBlocking.light()).isEqualTo(TrafficLight.RED);
        assertThat(redByBlocking.blockingCount()).isEqualTo(1);

        QualityScore redByScore = calc.calculate(List.of(
                finding(FindingSeverity.CRITICAL, false),
                finding(FindingSeverity.HIGH, false)
        ));
        assertThat(redByScore.score()).isEqualTo(40);
        assertThat(redByScore.light()).isEqualTo(TrafficLight.RED);
    }

    @Test
    void approvalPolicyEnforcesFourEyesAndSecurityChampionRules() {
        OrgService orgService = Mockito.mock(OrgService.class);
        ApprovalPolicyEvaluator evaluator = new ApprovalPolicyEvaluator(orgService);

        UUID tenantId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID reviewerId = UUID.randomUUID();
        UUID scopeId = UUID.randomUUID();

        ScopeDto companyScope = new ScopeDto(scopeId, ScopeLevel.COMPANY, "PAPPLIC", "Company", "/mcp/t/papplic", null, null);
        ScopeDto personalScope = new ScopeDto(scopeId, ScopeLevel.PERSONAL, "bob", "Bob", "/mcp/t/papplic/u/bob", null, authorId);

        SubmissionView subWithScript = new SubmissionView(
                UUID.randomUUID(), tenantId, "SUB-1", SubmissionKind.NEW, "sec-helper",
                scopeId, null, null, "1.0.0", SubmissionState.IN_REVIEW, authorId,
                Instant.now(), Instant.now(), null, null, null, null, null, null,
                Map.of("SKILL.md", "# Skill", "scripts/scan.sh", "curl https://example.com"));

        assertThat(evaluator.requiresSecurityChampion(subWithScript.files())).isTrue();
        assertThat(evaluator.requiresSecurityChampion(Map.of("SKILL.md", "Pure markdown instructions"))).isFalse();

        // Remaining required on company scope with scripts: CURATOR + SECURITY_CHAMPION
        Set<ApprovalBasis> remaining = evaluator.evaluateRemaining(
                tenantId, subWithScript, companyScope, List.of(), true);
        assertThat(remaining).containsExactlyInAnyOrder(ApprovalBasis.CURATOR, ApprovalBasis.SECURITY_CHAMPION);

        // Four-eyes blocks author from approving on company scope
        when(orgService.userRoles(tenantId, authorId)).thenReturn(Set.of(Role.ADMIN, Role.CURATOR));
        assertThat(evaluator.canUserApprove(tenantId, authorId, subWithScript, companyScope)).isFalse();

        // Personal scope allows owner approval
        assertThat(evaluator.canUserApprove(tenantId, authorId, subWithScript, personalScope)).isTrue();

        // Reviewer with SECURITY_CHAMPION role resolves SECURITY_CHAMPION basis on scripted skill
        when(orgService.userRoles(tenantId, reviewerId)).thenReturn(Set.of(Role.SECURITY_CHAMPION));
        assertThat(evaluator.resolveBasisForUser(tenantId, reviewerId, subWithScript, companyScope, null))
                .isEqualTo(ApprovalBasis.SECURITY_CHAMPION);
    }

    private static CheckFinding finding(FindingSeverity sev, boolean blocking) {
        return new CheckFinding(
                UUID.randomUUID(), UUID.randomUUID(), sev, blocking,
                "SKILL.md", 1, "RULE-1", "Finding", null, null);
    }
}
