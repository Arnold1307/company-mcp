package de.papplic.ccr.iam;

/**
 * Rolle einer {@link RoleBinding}. Gespeichert als Text ({@code role_binding.role}, ohne CHECK-Constraint).
 *
 * <p>AUDITOR (Q-5) darf Nachweise lesen, aber nicht bauen. Der Wert steht bewusst am Ende, damit die
 * Ordinalwerte von ADMIN, EDITOR und VIEWER unverändert bleiben (siehe {@code PatAuthenticationManager}).
 */
public enum Role {
    ADMIN, EDITOR, VIEWER, AUDITOR
}
