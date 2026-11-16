package de.adesso.ccr.governance;

import de.adesso.ccr.governance.GovernanceModels.HubMetricsDto;
import de.adesso.ccr.governance.GovernanceModels.SkillRecommendationDto;
import de.adesso.ccr.iam.TprPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/insights")
@RequiredArgsConstructor
public class InsightsController {

    private final InsightsService insights;

    @GetMapping("/metrics")
    public HubMetricsDto metrics(@AuthenticationPrincipal TprPrincipal principal) {
        return insights.metrics(principal.tenantId());
    }

    @GetMapping("/recommendations")
    public List<SkillRecommendationDto> recommendations(
            @AuthenticationPrincipal TprPrincipal principal,
            @RequestParam(defaultValue = "8") int limit
    ) {
        return insights.recommendations(principal, Math.min(Math.max(1, limit), 30));
    }
}
