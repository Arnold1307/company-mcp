package de.papplic.ccr.governance;

import de.papplic.ccr.governance.GovernanceModels.ApprovalBasis;
import de.papplic.ccr.governance.GovernanceModels.ApprovalRecord;
import de.papplic.ccr.governance.GovernanceModels.SubmissionKind;
import de.papplic.ccr.governance.GovernanceModels.SubmissionView;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.org.OrgModels.ScopeDto;
import de.papplic.ccr.org.OrgModels.ScopeLevel;
import de.papplic.ccr.org.OrgService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class ApprovalPolicyEvaluator implements ApprovalPolicyContract {

    private final OrgService orgService;

    @Override
    public Set<ApprovalBasis> evaluateRemaining(
            UUID tenantId,
            SubmissionView sub,
            ScopeDto targetScope,
            List<ApprovalRecord> existingApprovals,
            boolean hasSecurityRisk
    ) {
        if (targetScope.level() == ScopeLevel.PERSONAL) {
            boolean ownerApproved = existingApprovals.stream()
                    .anyMatch(a -> "APPROVE".equals(a.decision()) && a.basis() == ApprovalBasis.OWNER);
            return ownerApproved ? EnumSet.noneOf(ApprovalBasis.class) : EnumSet.of(ApprovalBasis.OWNER);
        }

        Set<ApprovalBasis> required = EnumSet.noneOf(ApprovalBasis.class);
        if (targetScope.level() == ScopeLevel.COMPANY || sub.kind() == SubmissionKind.PROMOTE) {
            required.add(ApprovalBasis.CURATOR);
        } else {
            required.add(ApprovalBasis.MAINTAINER);
        }

        if (hasSecurityRisk || sub.kind() == SubmissionKind.DEPRECATE) {
            required.add(ApprovalBasis.SECURITY_CHAMPION);
        }

        for (ApprovalRecord a : existingApprovals) {
            if ("APPROVE".equals(a.decision())) {
                required.remove(a.basis());
            }
        }
        return required;
    }

    public boolean requiresSecurityChampion(Map<String, String> files) {
        if (files == null || files.isEmpty()) return false;
        for (var entry : files.entrySet()) {
            String path = entry.getKey().toLowerCase(Locale.ROOT);
            if (path.startsWith("scripts/") || path.endsWith(".sh") || path.endsWith(".py")
                    || path.endsWith(".js") || path.endsWith(".ts") || path.endsWith(".ps1")) {
                return true;
            }
            String content = entry.getValue();
            if (content != null && (content.contains("chmod ") || content.contains("subprocess")
                    || content.contains("ProcessBuilder") || content.contains("curl ") || content.contains("wget "))) {
                return true;
            }
        }
        return false;
    }

    @Override
    public ApprovalBasis resolveBasisForUser(UUID tenantId, UUID userId, SubmissionView sub, ScopeDto targetScope, String requestedBasis) {
        Set<Role> roles = orgService.userRoles(tenantId, userId);

        if (targetScope.level() == ScopeLevel.PERSONAL) {
            if (!userId.equals(targetScope.ownerUserId()) && !roles.contains(Role.ADMIN) && !roles.contains(Role.PLATFORM_ADMIN)) {
                return null;
            }
            return ApprovalBasis.OWNER;
        }

        // Vier-Augen-Prinzip für alle gemeinsamen Scopes (PROJECT & COMPANY)
        if (userId.equals(sub.authorId())) {
            return null;
        }

        boolean isAdmin = roles.contains(Role.PLATFORM_ADMIN) || roles.contains(Role.ADMIN);
        boolean isCurator = isAdmin || roles.contains(Role.CURATOR);
        boolean isSecChamp = isAdmin || roles.contains(Role.SECURITY_CHAMPION) || roles.contains(Role.SECURITY_TEAM);
        boolean isMaintainer = isCurator || orgService.isScopeMaintainer(tenantId, userId, targetScope.id())
                || roles.contains(Role.REVIEWER);

        if (requestedBasis != null && !requestedBasis.isBlank()) {
            try {
                ApprovalBasis req = ApprovalBasis.valueOf(requestedBasis.trim().toUpperCase(Locale.ROOT));
                boolean allowed = switch (req) {
                    case CURATOR -> isCurator;
                    case SECURITY_CHAMPION -> isSecChamp;
                    case MAINTAINER -> isMaintainer;
                    case OWNER -> userId.equals(targetScope.ownerUserId()) || isAdmin;
                };
                if (allowed) return req;
            } catch (IllegalArgumentException ignored) {
                return null;
            }
            return null;
        }

        if (isSecChamp && requiresSecurityChampion(sub.files())) return ApprovalBasis.SECURITY_CHAMPION;
        if (isCurator) return ApprovalBasis.CURATOR;
        if (isSecChamp) return ApprovalBasis.SECURITY_CHAMPION;
        if (isMaintainer) return ApprovalBasis.MAINTAINER;
        return null;
    }

    public boolean canUserApprove(UUID tenantId, UUID userId, SubmissionView sub, ScopeDto targetScope) {
        return resolveBasisForUser(tenantId, userId, sub, targetScope, null) != null;
    }
}
