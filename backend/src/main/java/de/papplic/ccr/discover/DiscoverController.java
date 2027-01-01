package de.papplic.ccr.discover;

import de.papplic.ccr.discover.DiscoverModels.*;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.SkillPublicationDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/discover")
@RequiredArgsConstructor
public class DiscoverController {

    private final DiscoverService discoverService;

    @GetMapping("/repos")
    public List<DiscoverRepoResponse> listRepos(@AuthenticationPrincipal TprPrincipal principal) {
        return discoverService.listRepos(principal);
    }

    @PostMapping("/repos")
    @ResponseStatus(HttpStatus.CREATED)
    public DiscoverRepoResponse addRepo(
            @AuthenticationPrincipal TprPrincipal principal,
            @Valid @RequestBody AddRepoRequest request
    ) {
        return discoverService.addRepo(principal, request);
    }

    @DeleteMapping("/repos/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteRepo(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id
    ) {
        discoverService.deleteRepo(principal, id);
    }

    @GetMapping("/repos/{id}/skills")
    public List<RemoteSkillResponse> listSkills(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id
    ) {
        return discoverService.listSkills(principal, id);
    }

    @GetMapping("/repos/{id}/skills/content")
    public Map<String, String> getSkillContent(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id,
            @RequestParam String path
    ) {
        return Map.of("content", discoverService.getSkillContent(principal, id, path));
    }

    @PostMapping("/repos/{id}/favorite")
    public void favoriteRepo(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id
    ) {
        discoverService.toggleFavoriteRepo(principal, id, true);
    }

    @DeleteMapping("/repos/{id}/favorite")
    public void unfavoriteRepo(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id
    ) {
        discoverService.toggleFavoriteRepo(principal, id, false);
    }

    @PostMapping("/skills/favorite")
    @ResponseStatus(HttpStatus.CREATED)
    public FavoriteSkillResponse favoriteSkill(
            @AuthenticationPrincipal TprPrincipal principal,
            @Valid @RequestBody FavoriteSkillRequest request
    ) {
        return discoverService.favoriteSkill(principal, request);
    }

    @DeleteMapping("/skills/favorite")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeFavoriteSkill(
            @AuthenticationPrincipal TprPrincipal principal,
            @RequestParam UUID repoId,
            @RequestParam String skillPath
    ) {
        discoverService.removeFavoriteSkill(principal, repoId, skillPath);
    }

    @GetMapping("/skills/favorites")
    public List<FavoriteSkillResponse> listFavoriteSkills(@AuthenticationPrincipal TprPrincipal principal) {
        return discoverService.listFavoriteSkills(principal);
    }

    @PostMapping("/import")
    @ResponseStatus(HttpStatus.CREATED)
    public SkillPublicationDto importSkill(
            @AuthenticationPrincipal TprPrincipal principal,
            @Valid @RequestBody ImportSkillRequest request
    ) {
        return discoverService.importSkill(principal, request);
    }
}
