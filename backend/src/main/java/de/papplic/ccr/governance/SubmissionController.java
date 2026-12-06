package de.papplic.ccr.governance;

import de.papplic.ccr.ai.AiModels.DraftRequest;
import de.papplic.ccr.ai.AiModels.SkillDraft;
import de.papplic.ccr.ai.LlmGateway;
import de.papplic.ccr.governance.GovernanceModels.*;
import de.papplic.ccr.iam.TprPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/submissions")
@RequiredArgsConstructor
public class SubmissionController {

    private final SubmissionService submissions;
    private final SubmissionReviewCommentService reviewComments;
    private final LlmGateway llm;

    @GetMapping
    public List<SubmissionDto> list(
            @AuthenticationPrincipal TprPrincipal principal,
            @RequestParam(required = false) String state,
            @RequestParam(defaultValue = "false") boolean mine
    ) {
        return submissions.list(principal, state, mine);
    }

    @GetMapping("/{id}")
    public SubmissionDto get(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        return submissions.getDto(principal.tenantId(), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SubmissionDto create(
            @AuthenticationPrincipal TprPrincipal principal,
            @Valid @RequestBody CreateSubmissionRequest req
    ) {
        return submissions.create(principal, req);
    }

    @PutMapping("/{id}/files")
    public SubmissionDto updateFiles(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateFilesRequest req
    ) {
        return submissions.updateFiles(principal, id, req.files());
    }

    @PostMapping("/{id}/submit")
    public SubmissionDto submit(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        return submissions.submit(principal, id);
    }

    @PostMapping("/{id}/withdraw")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdraw(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        submissions.withdraw(principal, id);
    }

    @GetMapping("/{id}/diff")
    public SubmissionDiffDto diff(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        return submissions.diff(principal.tenantId(), id);
    }

    @GetMapping("/{id}/approvals")
    public ApprovalStatusDto approvals(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        return submissions.approvalStatus(principal, id);
    }

    @PostMapping("/{id}/decisions")
    public ApprovalStatusDto decide(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id,
            @Valid @RequestBody ApprovalDecisionRequest req
    ) {
        return submissions.decide(principal, id, req);
    }

    @GetMapping("/{id}/comments")
    public List<ReviewCommentDto> comments(@AuthenticationPrincipal TprPrincipal principal, @PathVariable UUID id) {
        return reviewComments.listComments(principal.tenantId(), id);
    }

    @PostMapping("/{id}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public ReviewCommentDto addComment(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id,
            @Valid @RequestBody CreateReviewCommentRequest req
    ) {
        return reviewComments.addComment(principal, id, req);
    }

    @PostMapping("/{id}/comments/{commentId}/resolve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resolveComment(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID commentId
    ) {
        reviewComments.resolveComment(principal, id, commentId);
    }

    @PostMapping("/draft-ai")
    public DraftSkillResponse draftWithAi(
            @AuthenticationPrincipal TprPrincipal principal,
            @Valid @RequestBody DraftSkillRequest req
    ) {
        SkillDraft draft = llm.draftSkill(new DraftRequest(
                principal.tenantId(), principal.userId(),
                req.name(), req.role(), req.category(), req.description(), req.example()));
        return new DraftSkillResponse(draft.skillMd(), draft.changelog());
    }
}
