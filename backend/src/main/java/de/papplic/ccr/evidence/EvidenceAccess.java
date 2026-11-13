package de.papplic.ccr.evidence;

import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.iam.exception.ForbiddenException;
import org.springframework.security.core.GrantedAuthority;

import java.util.List;

/**
 * Rechte für Nachweise (WS-06 T7, Spec A-7).
 *
 * <p>Lesen: {@link #AUTHORITY_AUDITOR} oder {@link #AUTHORITY_ADMIN}. Bauen: nur {@link #AUTHORITY_ADMIN}.
 *
 * <p>Lücke: Die Rolle AUDITOR fehlt im Java-Enum {@code iam.Role}. Eine Bindung mit dem Wert AUDITOR
 * würde beim Laden der Rollen scheitern, deshalb ist sie heute nicht vergebbar. Die Konstante hält die
 * Prüfung bereit, sobald {@code Role} erweitert wird. Projektmitglieder erhalten bewusst kein Leserecht,
 * bis der Nachweis einem Projekt zugeordnet ist (siehe Bericht).
 */
public final class EvidenceAccess {

    public static final String AUTHORITY_AUDITOR = "ROLE_AUDITOR";
    public static final String AUTHORITY_ADMIN = "ROLE_ADMIN";

    private EvidenceAccess() {}

    public static void requireReader(TprPrincipal principal) {
        requireAnyOf(principal, AUTHORITY_AUDITOR, AUTHORITY_ADMIN);
    }

    public static void requireBuilder(TprPrincipal principal) {
        requireAnyOf(principal, AUTHORITY_ADMIN);
    }

    private static void requireAnyOf(TprPrincipal principal, String... allowed) {
        List<String> allowedList = List.of(allowed);
        boolean granted = principal != null && principal.getAuthorities() != null
                && principal.getAuthorities().stream()
                        .map(GrantedAuthority::getAuthority)
                        .anyMatch(allowedList::contains);
        if (!granted) {
            throw new ForbiddenException("Nachweis: Rolle " + String.join(" oder ", allowedList) + " erforderlich");
        }
    }
}
