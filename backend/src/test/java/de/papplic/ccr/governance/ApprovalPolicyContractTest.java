package de.papplic.ccr.governance;

import de.papplic.ccr.governance.GovernanceModels.ApprovalBasis;
import de.papplic.ccr.governance.GovernanceModels.ApprovalRecord;
import de.papplic.ccr.governance.GovernanceModels.SubmissionKind;
import de.papplic.ccr.governance.GovernanceModels.SubmissionState;
import de.papplic.ccr.governance.GovernanceModels.SubmissionView;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.org.OrgModels.ScopeDto;
import de.papplic.ccr.org.OrgModels.ScopeLevel;
import de.papplic.ccr.org.OrgService;
import io.github.arnold1307.rulewright.ContractAutoConfiguration;
import io.github.arnold1307.rulewright.test.ContractApproval;
import io.github.arnold1307.rulewright.test.ContractTest;
import io.github.arnold1307.rulewright.test.TestValueSource;
import org.springframework.aop.framework.autoproxy.InfrastructureAdvisorAutoProxyCreator;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = {ApprovalPolicyContractTest.Config.class, ApprovalPolicyEvaluator.class})
class ApprovalPolicyContractTest {

    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID AUTHOR_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID OWNER_ID = UUID.fromString("00000000-0000-0000-0000-000000000020");
    private static final UUID CURATOR_ID = UUID.fromString("00000000-0000-0000-0000-000000000030");
    private static final UUID MAINTAINER_ID = UUID.fromString("00000000-0000-0000-0000-000000000040");
    private static final UUID SEC_CHAMP_ID = UUID.fromString("00000000-0000-0000-0000-000000000050");
    private static final UUID PROJECT_SCOPE_ID = UUID.fromString("00000000-0000-0000-0000-000000000100");
    private static final UUID COMPANY_SCOPE_ID = UUID.fromString("00000000-0000-0000-0000-000000000200");
    private static final UUID PERSONAL_SCOPE_ID = UUID.fromString("00000000-0000-0000-0000-000000000300");

    @TestConfiguration(proxyBeanMethods = false)
    @Import(ContractAutoConfiguration.class)
    static class Config {
        @Bean
        static InfrastructureAdvisorAutoProxyCreator rulewrightAutoProxyCreator() {
            var creator = new InfrastructureAdvisorAutoProxyCreator();
            creator.setProxyTargetClass(true);
            return creator;
        }

        @Bean
        OrgService orgService() {
            OrgService org = mock(OrgService.class);
            when(org.userRoles(any(), any())).thenAnswer(inv -> {
                UUID userId = inv.getArgument(1);
                if (CURATOR_ID.equals(userId)) return Set.of(Role.CURATOR);
                if (SEC_CHAMP_ID.equals(userId)) return Set.of(Role.SECURITY_CHAMPION);
                if (AUTHOR_ID.equals(userId)) return Set.of(Role.CURATOR);
                return Set.of(Role.EDITOR);
            });
            when(org.isScopeMaintainer(any(), any(), any())).thenAnswer(inv ->
                    MAINTAINER_ID.equals(inv.getArgument(1)));
            return org;
        }

        /** Negative example: allows the author to self-approve in shared scopes. */
        @Bean(defaultCandidate = false)
        ApprovalPolicyContract allowsSelfApproval(ApprovalPolicyEvaluator delegate) {
            return new ApprovalPolicyContract() {
                @Override
                public Set<ApprovalBasis> evaluateRemaining(UUID tenantId, SubmissionView sub, ScopeDto targetScope,
                                                            List<ApprovalRecord> existingApprovals, boolean hasSecurityRisk) {
                    return delegate.evaluateRemaining(tenantId, sub, targetScope, existingApprovals, hasSecurityRisk);
                }

                @Override
                public ApprovalBasis resolveBasisForUser(UUID tenantId, UUID userId, SubmissionView sub,
                                                         ScopeDto targetScope, String requestedBasis) {
                    if (targetScope.level() != ScopeLevel.PERSONAL && userId.equals(sub.authorId())) {
                        return ApprovalBasis.CURATOR;
                    }
                    return delegate.resolveBasisForUser(tenantId, userId, sub, targetScope, requestedBasis);
                }
            };
        }
    }

    @TestValueSource
    List<UUID> ids() {
        return List.of(AUTHOR_ID, OWNER_ID, CURATOR_ID, MAINTAINER_ID, SEC_CHAMP_ID, TENANT_ID);
    }

    @TestValueSource
    List<SubmissionView> submissions() {
        List<SubmissionView> list = new ArrayList<>();
        for (SubmissionKind kind : SubmissionKind.values()) {
            list.add(new SubmissionView(UUID.randomUUID(), TENANT_ID, "SUB-" + kind, kind, "demo-skill",
                    PROJECT_SCOPE_ID, null, null, "1.0.0", SubmissionState.IN_REVIEW, AUTHOR_ID,
                    Instant.EPOCH, Instant.EPOCH, null, null, null, null, null, null, Map.of("SKILL.md", "body")));
        }
        return list;
    }

    @TestValueSource
    List<ScopeDto> scopes() {
        return List.of(
                new ScopeDto(PERSONAL_SCOPE_ID, ScopeLevel.PERSONAL, "u-owner", "Personal", "/mcp/u", null, OWNER_ID),
                new ScopeDto(PROJECT_SCOPE_ID, ScopeLevel.PROJECT, "p-demo", "Project", "/mcp/p", UUID.randomUUID(), null),
                new ScopeDto(COMPANY_SCOPE_ID, ScopeLevel.COMPANY, "company", "Company", "/mcp/c", null, null)
        );
    }

    @TestValueSource
    List<ApprovalRecord> approvals() {
        List<ApprovalRecord> list = new ArrayList<>();
        UUID subId = UUID.randomUUID();
        for (ApprovalBasis basis : ApprovalBasis.values()) {
            list.add(new ApprovalRecord(UUID.randomUUID(), subId, CURATOR_ID, basis, "APPROVE", "ok", Instant.EPOCH));
            list.add(new ApprovalRecord(UUID.randomUUID(), subId, CURATOR_ID, basis, "REQUEST_CHANGES", "fix", Instant.EPOCH));
        }
        return list;
    }

    @TestValueSource
    List<String> requestedBases() {
        return Arrays.asList(null, "", "CURATOR", "MAINTAINER", "SECURITY_CHAMPION", "OWNER", "UNKNOWN");
    }

    @ContractApproval(ApprovalPolicyContract.class)
    void contractIsApproved() {}

    @ContractTest(value = ApprovalPolicyContract.class, bean = "approvalPolicyEvaluator")
    void approvalPolicyKeepsContract() {}

    @ContractTest(value = ApprovalPolicyContract.class, bean = "allowsSelfApproval", expectViolation = true)
    void contractDetectsSelfApproval() {}
}
