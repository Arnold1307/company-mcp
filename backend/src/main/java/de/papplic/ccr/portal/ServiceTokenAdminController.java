package de.papplic.ccr.portal;

import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.TprPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Administration of tenant-scoped service tokens for {@code X-Company-Mcp-Token}.
 * ADMIN role of the tenant only. The token value is returned once, at creation.
 */
@RestController
@RequestMapping("/api/v1/admin/service-tokens")
@RequiredArgsConstructor
public class ServiceTokenAdminController {

    private final ServiceTokenService serviceTokenService;
    private final RBACAuthorizer rbac;

    public record CreateServiceTokenRequest(
            @NotBlank @Size(max = ServiceTokenService.MAX_NAME_LENGTH) String name,
            Set<String> scopes) {}

    @PostMapping
    public ResponseEntity<ServiceTokenService.IssuedToken> create(
            @AuthenticationPrincipal TprPrincipal principal,
            @Valid @RequestBody CreateServiceTokenRequest request) {
        rbac.requireAdmin(principal.tenantId(), principal);
        try {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(serviceTokenService.create(principal.tenantId(), request.name(), request.scopes()));
        } catch (IllegalArgumentException e) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @GetMapping
    public List<ServiceTokenService.TokenSummary> list(@AuthenticationPrincipal TprPrincipal principal) {
        rbac.requireAdmin(principal.tenantId(), principal);
        return serviceTokenService.list(principal.tenantId());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal TprPrincipal principal,
                                       @PathVariable UUID id) {
        rbac.requireAdmin(principal.tenantId(), principal);
        return serviceTokenService.revoke(principal.tenantId(), id)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }
}
