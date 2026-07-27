package de.papplic.ccr.oauth2;

import de.papplic.ccr.iam.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.util.*;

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

    private final RoleBindingRepository roleBindingRepository;
    private final ProjectRepository projectRepository;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final Scheduler virtualScheduler;

    public OAuth2CallbackController(RoleBindingRepository roleBindingRepository,
                                    ProjectRepository projectRepository,
                                    TenantContext tenantContext,
                                    TransactionTemplate transactionTemplate,
                                    Scheduler virtualScheduler) {
        this.roleBindingRepository = roleBindingRepository;
        this.projectRepository = projectRepository;
        this.tenantContext = tenantContext;
        this.transactionTemplate = transactionTemplate;
        this.virtualScheduler = virtualScheduler;
    }

    @GetMapping("/me")
    public Mono<ResponseEntity<Map<String, Object>>> me() {
        return ReactiveSecurityContextHolder.getContext()
                .map(ctx -> ctx.getAuthentication())
                .flatMap(auth -> Mono.fromCallable(() -> describe(auth)).subscribeOn(virtualScheduler))
                .map(ResponseEntity::ok)
                .switchIfEmpty(Mono.just(ResponseEntity.status(401).build()));
    }

    private Map<String, Object> describe(Authentication authentication) {
        Object principal = authentication.getPrincipal();
        Map<String, Object> body = new LinkedHashMap<>();

        if (principal instanceof TprPrincipal tpr) {
            body.put("userId",   tpr.userId()   == null ? null : tpr.userId().toString());
            body.put("tenantId", tpr.tenantId() == null ? null : tpr.tenantId().toString());
            body.put("username", tpr.username());
            body.put("authType", "PAT");
            body.put("projects", resolveProjects(tpr));
        } else if (principal instanceof OidcUser oidc) {
            body.put("subject",  oidc.getSubject());
            body.put("email",    oidc.getEmail());
            body.put("name",     oidc.getFullName());
            body.put("tenantId", oidc.getClaimAsString(JwtTokenExtractor.CLAIM_TENANT_ID));
            body.put("oid",      oidc.getClaimAsString(JwtTokenExtractor.CLAIM_OID));
            body.put("authType", "OIDC");
            body.put("projects", List.of());
        } else {
            body.put("name",     authentication.getName());
            body.put("authType", "UNKNOWN");
            body.put("projects", List.of());
        }

        List<String> authorities = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();
        body.put("authorities", authorities);
        return body;
    }

    private List<Map<String, Object>> resolveProjects(TprPrincipal tpr) {
        if (tpr.userId() == null || tpr.tenantId() == null) return List.of();
        List<Map<String, Object>> result = transactionTemplate.execute(status -> {
            tenantContext.activate(tpr.tenantId());
            List<RoleBinding> bindings = roleBindingRepository
                    .findByUserIdAndScopeType(tpr.userId(), ScopeType.PROJECT);

            // Bulk fetch all projects to avoid N+1 query
            List<UUID> scopeIds = bindings.stream()
                    .map(RoleBinding::getScopeId)
                    .toList();
            Map<UUID, Project> projectsById = projectRepository.findAllById(scopeIds).stream()
                    .collect(java.util.stream.Collectors.toMap(Project::getId, p -> p));

            List<Map<String, Object>> projects = new ArrayList<>();
            for (RoleBinding rb : bindings) {
                Project proj = projectsById.get(rb.getScopeId());
                if (proj != null) {
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("id",   proj.getId().toString());
                    entry.put("slug", proj.getSlug());
                    entry.put("name", proj.getName());
                    entry.put("role", rb.getRole().name());
                    projects.add(entry);
                }
            }
            return projects;
        });
        return result != null ? result : List.of();
    }
}
