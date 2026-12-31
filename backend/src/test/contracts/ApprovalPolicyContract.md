# Contract ApprovalPolicyContract

## evaluateRemaining(UUID tenantId, SubmissionView sub, ScopeDto targetScope, List existingApprovals, boolean hasSecurityRisk): Set

- Requires: `#sub != null`
- Requires: `#targetScope != null`
- Requires: `#existingApprovals != null`
- AP-1 Personal scopes require only OWNER until an OWNER approval exists: `#result != null and (#targetScope.level.name() != 'PERSONAL' or (#result.contains(T(de.papplic.ccr.governance.GovernanceModels$ApprovalBasis).OWNER) == (#existingApprovals.?[decision == 'APPROVE' and basis.name() == 'OWNER'].isEmpty()) and #result.size() <= 1))`
- AP-2 Company scopes or promotions require CURATOR until approved by CURATOR: `#result != null and (#targetScope.level.name() == 'PERSONAL' or !(#targetScope.level.name() == 'COMPANY' or #sub.kind.name() == 'PROMOTE') or #result.contains(T(de.papplic.ccr.governance.GovernanceModels$ApprovalBasis).CURATOR) == (#existingApprovals.?[decision == 'APPROVE' and basis.name() == 'CURATOR'].isEmpty()))`
- AP-3 Non-company non-promotion scopes require MAINTAINER until approved by MAINTAINER: `#result != null and (#targetScope.level.name() == 'PERSONAL' or (#targetScope.level.name() == 'COMPANY' or #sub.kind.name() == 'PROMOTE') or #result.contains(T(de.papplic.ccr.governance.GovernanceModels$ApprovalBasis).MAINTAINER) == (#existingApprovals.?[decision == 'APPROVE' and basis.name() == 'MAINTAINER'].isEmpty()))`
- AP-4 Security risks or deprecations require SECURITY_CHAMPION until approved: `#result != null and (#targetScope.level.name() == 'PERSONAL' or !(#hasSecurityRisk or #sub.kind.name() == 'DEPRECATE') or #result.contains(T(de.papplic.ccr.governance.GovernanceModels$ApprovalBasis).SECURITY_CHAMPION) == (#existingApprovals.?[decision == 'APPROVE' and basis.name() == 'SECURITY_CHAMPION'].isEmpty()))`

## resolveBasisForUser(UUID tenantId, UUID userId, SubmissionView sub, ScopeDto targetScope, String requestedBasis): ApprovalBasis

- Requires: `#tenantId != null`
- Requires: `#userId != null`
- Requires: `#sub != null`
- Requires: `#targetScope != null`
- AP-5 Four-eyes principle: authors cannot approve in shared scopes: `#targetScope.level.name() == 'PERSONAL' or !#userId.equals(#sub.authorId) or #result == null`
- AP-6 Owners can always approve in their personal scope as OWNER: `#targetScope.level.name() != 'PERSONAL' or !#userId.equals(#targetScope.ownerUserId) or (#result != null and #result.name() == 'OWNER')`
