package de.adesso.ccr.ai;

import de.adesso.ccr.ai.AiModels.*;

public interface LlmGateway {
    SkillDraft draftSkill(DraftRequest request);
    ReviewResult reviewSkill(ReviewRequest request);
    SemverAssessment classifySemver(SemverRequest request);
}
