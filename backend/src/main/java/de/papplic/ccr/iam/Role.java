package de.papplic.ccr.iam;

/**
 * Rolle einer {@link RoleBinding}. Gespeichert als Text ({@code role_binding.role}, ohne CHECK-Constraint).
 *
 * <p>AUDITOR (Q-5) darf Nachweise lesen, aber nicht bauen. RELEASE_MANAGER (Q-4) gibt Gate 3 frei und darf
 * Nachweise lesen, aber nicht bauen. Die Werte stehen bewusst am Ende, damit die Ordinalwerte von ADMIN,
 * EDITOR und VIEWER unverändert bleiben (siehe {@code PatAuthenticationManager}).
 */
public enum Role {
    ADMIN, EDITOR, VIEWER, AUDITOR, RELEASE_MANAGER,
    CURATOR, REVIEWER, SECURITY_CHAMPION, PLATFORM_ADMIN, SECURITY_TEAM
}
