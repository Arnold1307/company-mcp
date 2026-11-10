package de.papplic.ccr.portal.dto;

import de.papplic.ccr.iam.AppUser;

import java.util.UUID;

/** Minimal user view for the member invite search. */
public record UserSummary(UUID id, String username, String email) {

    public static UserSummary from(AppUser u) {
        return new UserSummary(u.getId(), u.getUsername(), u.getEmail());
    }
}
