package de.papplic.ccr.iam;

/**
 * The provisioning role assigned to an {@link AppUser}, derived from the Entra ID
 * {@code roles} (app-role) claim during OIDC login.
 *
 * <p>Declared in descending order of privilege so that {@link Enum#ordinal()} can be
 * used to pick the most-privileged role when a token carries several app-role
 * assignments ({@code ADMIN} wins over {@code EDITOR} wins over {@code VIEWER} wins
 * over {@code NONE}).
 *
 * <p>{@link #NONE} models an authenticated user with no granted capabilities; it maps
 * to no {@link Role} binding at all (read of nothing). The other three map 1:1 onto the
 * existing {@link Role} enum used by {@code role_binding} / {@code RBACAuthorizer}.
 */
public enum AppRole {
    ADMIN,
    EDITOR,
    VIEWER,
    NONE;

    /** The default role for a freshly provisioned user with no recognized app-role claim. */
    public static final AppRole DEFAULT = VIEWER;

    /**
     * @return the equivalent {@link Role} for role-binding purposes, or {@code null} for
     *         {@link #NONE} (which grants no binding).
     */
    public Role toRole() {
        return switch (this) {
            case ADMIN -> Role.ADMIN;
            case EDITOR -> Role.EDITOR;
            case VIEWER -> Role.VIEWER;
            case NONE -> null;
        };
    }
}
