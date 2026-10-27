package de.papplic.ccr.portal.dto;

import de.papplic.ccr.iam.MembershipService;

import java.util.UUID;

/** One role binding of a tenant member. */
public record MemberResponse(UUID userId, String username, String email, String scopeType, UUID scopeId, String role) {

    public static MemberResponse from(MembershipService.Member m) {
        var rb = m.binding();
        var u = m.user();
        return new MemberResponse(u.getId(), u.getUsername(), u.getEmail(),
                rb.getScopeType().name(), rb.getScopeId(), rb.getRole().name());
    }
}
