package de.papplic.ccr.oauth2;

import de.papplic.ccr.iam.TprAuthentication;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Replaces the Entra identity of a session with the internal principal the API works with.
 * Runs on every request and reads the roles from the database, as for access tokens, so that a
 * changed role or a deactivated user takes effect immediately and not only after the next login.
 * Not a {@code @Component}, to run only inside the security filter chain.
 */
@RequiredArgsConstructor
public class OidcSessionFilter extends OncePerRequestFilter {

    private final OidcSessionPrincipals principals;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof OidcUser user) {
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            principals.current(user).ifPresent(principal -> context.setAuthentication(
                    new TprAuthentication(principal, principal.authorities(), TprAuthentication.OIDC)));
            SecurityContextHolder.setContext(context);
        }
        chain.doFilter(request, response);
    }
}
