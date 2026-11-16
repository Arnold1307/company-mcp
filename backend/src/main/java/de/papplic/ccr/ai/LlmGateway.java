package de.papplic.ccr.ai;

import de.papplic.ccr.ai.AiModels.*;

public interface LlmGateway {
    SkillDraft draftSkill(DraftRequest request);
    ReviewResult reviewSkill(ReviewRequest request);
    SemverAssessment classifySemver(SemverRequest request);
}
