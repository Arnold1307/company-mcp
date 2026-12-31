package de.papplic.ccr.governance;

import de.papplic.ccr.governance.GovernanceModels.ApprovalBasis;
import de.papplic.ccr.governance.GovernanceModels.ApprovalRecord;
import de.papplic.ccr.governance.GovernanceModels.SubmissionView;
import de.papplic.ccr.org.OrgModels.ScopeDto;
import io.github.arnold1307.rulewright.Requires;
import io.github.arnold1307.rulewright.Rule;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Rules for skill submission approval policies and four-eyes enforcement.
 * Checked by ApprovalPolicyContractTest. Changed only on explicit request, never to make a test pass.
 */
public interface ApprovalPolicyContract {

    @Requires({"#sub != null", "#targetScope != null", "#existingApprovals != null"})
    @Rule(id = "AP-1", text = "Personal scopes require only OWNER until an OWNER approval exists",
            holds = "#result != null and (#targetScope.level.name() != 'PERSONAL'"
                    + " or (#result.contains(T(de.papplic.ccr.governance.GovernanceModels$ApprovalBasis).OWNER)"
                    + " == (#existingApprovals.?[decision == 'APPROVE' and basis.name() == 'OWNER'].isEmpty())"
                    + " and #result.size() <= 1))")
    @Rule(id = "AP-2", text = "Company scopes or promotions require CURATOR until approved by CURATOR",
            holds = "#result != null and (#targetScope.level.name() == 'PERSONAL'"
                    + " or !(#targetScope.level.name() == 'COMPANY' or #sub.kind.name() == 'PROMOTE')"
                    + " or #result.contains(T(de.papplic.ccr.governance.GovernanceModels$ApprovalBasis).CURATOR)"
                    + " == (#existingApprovals.?[decision == 'APPROVE' and basis.name() == 'CURATOR'].isEmpty()))")
    @Rule(id = "AP-3", text = "Non-company non-promotion scopes require MAINTAINER until approved by MAINTAINER",
            holds = "#result != null and (#targetScope.level.name() == 'PERSONAL'"
                    + " or (#targetScope.level.name() == 'COMPANY' or #sub.kind.name() == 'PROMOTE')"
                    + " or #result.contains(T(de.papplic.ccr.governance.GovernanceModels$ApprovalBasis).MAINTAINER)"
                    + " == (#existingApprovals.?[decision == 'APPROVE' and basis.name() == 'MAINTAINER'].isEmpty()))")
    @Rule(id = "AP-4", text = "Security risks or deprecations require SECURITY_CHAMPION until approved",
            holds = "#result != null and (#targetScope.level.name() == 'PERSONAL'"
                    + " or !(#hasSecurityRisk or #sub.kind.name() == 'DEPRECATE')"
                    + " or #result.contains(T(de.papplic.ccr.governance.GovernanceModels$ApprovalBasis).SECURITY_CHAMPION)"
                    + " == (#existingApprovals.?[decision == 'APPROVE' and basis.name() == 'SECURITY_CHAMPION'].isEmpty()))")
    Set<ApprovalBasis> evaluateRemaining(
            UUID tenantId,
            SubmissionView sub,
            ScopeDto targetScope,
            List<ApprovalRecord> existingApprovals,
            boolean hasSecurityRisk);

    @Requires({"#tenantId != null", "#userId != null", "#sub != null", "#targetScope != null"})
    @Rule(id = "AP-5", text = "Four-eyes principle: authors cannot approve in shared scopes",
            holds = "#targetScope.level.name() == 'PERSONAL' or !#userId.equals(#sub.authorId) or #result == null")
    @Rule(id = "AP-6", text = "Owners can always approve in their personal scope as OWNER",
            holds = "#targetScope.level.name() != 'PERSONAL' or !#userId.equals(#targetScope.ownerUserId)"
                    + " or (#result != null and #result.name() == 'OWNER')")
    ApprovalBasis resolveBasisForUser(
            UUID tenantId,
            UUID userId,
            SubmissionView sub,
            ScopeDto targetScope,
            String requestedBasis);
}
