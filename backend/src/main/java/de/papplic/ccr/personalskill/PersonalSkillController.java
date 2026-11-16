package de.papplic.ccr.personalskill;

import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.personalskill.PersonalSkillModels.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/my-skills")
@RequiredArgsConstructor
public class PersonalSkillController {

    private final PersonalSkillService skillService;
    private final PersonalSkillCreatorService creatorService;

    @PostMapping("/chat")
    public ChatMessageResponse chat(
            @AuthenticationPrincipal TprPrincipal principal,
            @Valid @RequestBody ChatMessageRequest request
    ) {
        return creatorService.chat(principal.tenantId(), request);
    }

    @PostMapping("/audit")
    public SkillAuditResponse auditSkill(
            @AuthenticationPrincipal TprPrincipal principal,
            @Valid @RequestBody SkillAuditRequest request
    ) {
        return creatorService.auditSkill(principal.tenantId(), request);
    }

    @PostMapping("/test")
    public SkillTestResponse testSkill(
            @AuthenticationPrincipal TprPrincipal principal,
            @Valid @RequestBody SkillTestRequest request
    ) {
        return creatorService.testSkill(principal.tenantId(), request);
    }

    @PostMapping("/benchmark")
    public SkillBenchmarkResponse benchmarkSkill(
            @AuthenticationPrincipal TprPrincipal principal,
            @RequestBody SkillBenchmarkRequest request
    ) {
        return creatorService.runBenchmark(principal.tenantId(), request);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PersonalSkillResponse save(
            @AuthenticationPrincipal TprPrincipal principal,
            @Valid @RequestBody SavePersonalSkillRequest request
    ) {
        return skillService.save(principal, request);
    }

    @GetMapping
    public List<PersonalSkillResponse> listMine(@AuthenticationPrincipal TprPrincipal principal) {
        return skillService.listMine(principal);
    }

    @GetMapping("/{id}")
    public PersonalSkillResponse getById(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id
    ) {
        return skillService.getById(principal, id);
    }

    @PutMapping("/{id}")
    public PersonalSkillResponse update(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id,
            @Valid @RequestBody SavePersonalSkillRequest request
    ) {
        return skillService.update(principal, id, request);
    }

    @GetMapping("/{id}/versions")
    public List<PersonalSkillVersionResponse> listVersions(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id
    ) {
        return skillService.listVersions(principal, id);
    }

    @PostMapping("/{id}/versions/{versionNumber}/activate")
    public PersonalSkillResponse activateVersion(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id,
            @PathVariable Integer versionNumber
    ) {
        return skillService.activateVersion(principal, id, versionNumber);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        skillService.delete(principal, id);
    }

    @PostMapping("/{id}/publish-to-team")
    public PersonalSkillResponse publishToTeam(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id,
            @Valid @RequestBody PublishToTeamRequest request
    ) {
        return skillService.publishToTeam(principal, id, request);
    }

    @PostMapping("/fork/{skillId}")
    @ResponseStatus(HttpStatus.CREATED)
    public PersonalSkillResponse forkFromCatalog(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID skillId
    ) {
        return skillService.forkFromCatalog(principal, skillId);
    }

    @PostMapping("/{id}/publish-link")
    public PersonalSkillResponse markAsPublished(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id,
            @RequestParam String categoryName,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) String skillSlug
    ) {
        return skillService.markAsPublished(principal, id, categoryName, categoryId, skillSlug);
    }

    @DeleteMapping("/{id}/publish-link")
    public PersonalSkillResponse unpublish(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id
    ) {
        return skillService.unpublishLink(principal, id);
    }

    @GetMapping("/{id}/export-zip")
    public ResponseEntity<byte[]> exportZip(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id
    ) {
        byte[] zipBytes = skillService.exportSkillZip(principal, id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"personal-skill-bundle-" + id + ".zip\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(zipBytes);
    }
}
