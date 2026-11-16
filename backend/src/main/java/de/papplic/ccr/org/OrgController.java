package de.papplic.ccr.org;

import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.org.OrgModels.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class OrgController {

    private final OrgService orgService;
    private final RBACAuthorizer rbac;

    @GetMapping("/me")
    public MeDto me(@AuthenticationPrincipal TprPrincipal principal) {
        return orgService.me(principal);
    }

    @GetMapping("/scopes")
    public List<ScopeDto> scopes(@AuthenticationPrincipal TprPrincipal principal) {
        return orgService.visibleScopes(principal);
    }

    @GetMapping("/teams")
    public List<TeamDto> listTeams(@AuthenticationPrincipal TprPrincipal principal) {
        return orgService.listTeams(principal.tenantId());
    }

    @GetMapping("/teams/{id}")
    public TeamDto getTeam(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        return orgService.getTeam(principal.tenantId(), id);
    }

    @PostMapping("/teams")
    public ResponseEntity<TeamDto> createTeam(@AuthenticationPrincipal TprPrincipal principal,
                                              @Valid @RequestBody CreateTeamRequest request) {
        rbac.requireAdmin(principal.tenantId(), principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(orgService.createTeam(principal.tenantId(), request));
    }

    @PutMapping("/teams/{id}")
    public TeamDto updateTeam(@AuthenticationPrincipal TprPrincipal principal,
                              @PathVariable UUID id,
                              @Valid @RequestBody UpdateTeamRequest request) {
        rbac.requireAdmin(principal.tenantId(), principal);
        return orgService.updateTeam(principal.tenantId(), id, request);
    }

    @DeleteMapping("/teams/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteTeam(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        rbac.requireAdmin(principal.tenantId(), principal);
        orgService.deleteTeam(principal.tenantId(), id);
    }

    @GetMapping("/teams/{id}/members")
    public List<TeamMemberDto> listTeamMembers(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        return orgService.listTeamMembers(principal.tenantId(), id);
    }

    @PostMapping("/teams/{id}/members")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void addTeamMember(@AuthenticationPrincipal TprPrincipal principal,
                              @PathVariable UUID id,
                              @Valid @RequestBody AddTeamMemberRequest request) {
        rbac.requireAdmin(principal.tenantId(), principal);
        orgService.addTeamMember(principal.tenantId(), id, request.userId());
    }

    @DeleteMapping("/teams/{id}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeTeamMember(@AuthenticationPrincipal TprPrincipal principal,
                                 @PathVariable UUID id,
                                 @PathVariable UUID userId) {
        rbac.requireAdmin(principal.tenantId(), principal);
        orgService.removeTeamMember(principal.tenantId(), id, userId);
    }

    @GetMapping("/categories")
    public List<CategoryDto> listCategories(@AuthenticationPrincipal TprPrincipal principal) {
        return orgService.listCategories(principal.tenantId());
    }

    @PostMapping("/categories")
    public ResponseEntity<CategoryDto> createCategory(@AuthenticationPrincipal TprPrincipal principal,
                                                      @Valid @RequestBody CreateCategoryRequest request) {
        rbac.requireCuratorOrAdmin(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(orgService.createCategory(principal.tenantId(), request));
    }

    @DeleteMapping("/categories/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCategory(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        rbac.requireAdmin(principal.tenantId(), principal);
        orgService.deleteCategory(principal.tenantId(), id);
    }
}
