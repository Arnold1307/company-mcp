package de.papplic.ccr.oauth2;

import de.papplic.ccr.iam.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;

/**
 * Surfaces the currently authenticated identity after the OAuth2 / OIDC authorization
 * code flow completes or via PAT authentication.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class OAuth2CallbackController {

    private final RoleBindingRepository roleBindingRepository;
    private final ProjectRepository projectRepository;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;

    public OAuth2CallbackController(RoleBindingRepository roleBindingRepository,
                                    ProjectRepository projectRepository,
                                    TenantContext tenantContext,
                                    TransactionTemplate transactionTemplate) {
        this.roleBindingRepository = roleBindingRepository;
        this.projectRepository = projectRepository;
        this.tenantContext = tenantContext;
        this.transactionTemplate = transactionTemplate;
    }

    @GetMapping("/me")
    public ResponseEntity<Map<String, Object>> me() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return ResponseEntity.status(401).build();
        }
        return ResponseEntity.ok(describe(auth));
    }

    private Map<String, Object> describe(Authentication authentication) {
        Object principal = authentication.getPrincipal();
        Map<String, Object> body = new LinkedHashMap<>();

        if (principal instanceof TprPrincipal tpr) {
            body.put("userId",   tpr.userId()   == null ? null : tpr.userId().toString());
            body.put("tenantId", tpr.tenantId() == null ? null : tpr.tenantId().toString());
            body.put("username", tpr.username());
            body.put("authType", authentication instanceof TprAuthentication tprAuth
                    ? tprAuth.getAuthType() : TprAuthentication.PAT);
            resolveTenantRole(tpr).ifPresent(role -> body.put("role", role.name()));
            body.put("projects", resolveProjects(tpr));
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

    /** The role on the tenant itself; roles on single projects are listed in {@code projects}. */
    private Optional<Role> resolveTenantRole(TprPrincipal tpr) {
        if (tpr.userId() == null || tpr.tenantId() == null) return Optional.empty();
        return transactionTemplate.execute(status -> {
            tenantContext.activate(tpr.tenantId());
            return roleBindingRepository.findByUserIdAndScopeType(tpr.userId(), ScopeType.TENANT).stream()
                    .filter(rb -> tpr.tenantId().equals(rb.getScopeId()))
                    .map(RoleBinding::getRole)
                    .min(Comparator.naturalOrder());
        });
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
