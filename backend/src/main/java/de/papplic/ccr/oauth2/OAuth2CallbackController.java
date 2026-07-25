package de.papplic.ccr.oauth2;

import de.papplic.ccr.iam.TprPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Surfaces the currently authenticated identity after the OAuth2 / OIDC authorization
 * code flow completes.
 *
 * <p>The authorization redirect ({@code /oauth2/authorization/entra-id}) and the callback
 * ({@code /login/oauth2/code/entra-id}) themselves are handled by Spring Security's
 * reactive {@code oauth2Login()} filters (see
 * {@link de.papplic.ccr.config.SecurityConfig}). Once the flow establishes a session, the
 * Angular portal calls {@code GET /api/v1/auth/me} to learn who is signed in.
 *
 * <p>The endpoint is intentionally principal-shape agnostic: it works both for OIDC
 * sessions (principal is an {@link OidcUser}) and for PAT-authenticated API calls
 * (principal is a {@link TprPrincipal}).
 */
@RestController
@RequestMapping("/api/v1/auth")
public class OAuth2CallbackController {

    @GetMapping("/me")
    public Mono<ResponseEntity<Map<String, Object>>> me() {
        return ReactiveSecurityContextHolder.getContext()
                .map(context -> context.getAuthentication())
                .map(this::describe)
                .map(ResponseEntity::ok)
                .switchIfEmpty(Mono.just(ResponseEntity.status(401).build()));
    }

    private Map<String, Object> describe(Authentication authentication) {
        Object principal = authentication.getPrincipal();
        Map<String, Object> body = new LinkedHashMap<>();

        if (principal instanceof TprPrincipal tpr) {
            body.put("userId", tpr.userId() == null ? null : tpr.userId().toString());
            body.put("tenantId", tpr.tenantId() == null ? null : tpr.tenantId().toString());
            body.put("username", tpr.username());
            body.put("authType", "PAT");
        } else if (principal instanceof OidcUser oidc) {
            body.put("subject", oidc.getSubject());
            body.put("email", oidc.getEmail());
            body.put("name", oidc.getFullName());
            body.put("tenantId", oidc.getClaimAsString(JwtTokenExtractor.CLAIM_TENANT_ID));
            body.put("oid", oidc.getClaimAsString(JwtTokenExtractor.CLAIM_OID));
            body.put("authType", "OIDC");
        } else {
            body.put("name", authentication.getName());
            body.put("authType", "UNKNOWN");
        }

        List<String> authorities = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();
        body.put("authorities", authorities);
        return body;
    }
}
