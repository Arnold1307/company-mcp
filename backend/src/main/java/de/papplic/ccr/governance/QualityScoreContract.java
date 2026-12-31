package de.papplic.ccr.governance;

import de.papplic.ccr.governance.GovernanceModels.CheckFinding;
import de.papplic.ccr.governance.GovernanceModels.QualityScore;
import io.github.arnold1307.rulewright.Requires;
import io.github.arnold1307.rulewright.Rule;

import java.util.List;

/**
 * Rules for the skill submission quality score and traffic light.
 * Checked by QualityScoreContractTest. Changed only on explicit request, never to make a test pass.
 */
public interface QualityScoreContract {

    @Requires("#findings != null")
    @Rule(id = "QS-1", text = "Quality score is always between 0 and 100 inclusive",
            holds = "#result != null and #result.score >= 0 and #result.score <= 100")
    @Rule(id = "QS-2", text = "Finding and blocking counts match the input list",
            holds = "#result != null and #result.findingCount == #findings.size()"
                    + " and #result.blockingCount == #findings.?[blocking].size()")
    @Rule(id = "QS-3", text = "Score equals 100 minus severity deductions clamped at 0",
            holds = "#result != null and #result.score == T(Math).max(0, 100 - ("
                    + "40 * #findings.?[severity.name() == 'CRITICAL'].size()"
                    + " + 20 * #findings.?[severity.name() == 'HIGH'].size()"
                    + " + 10 * #findings.?[severity.name() == 'MEDIUM'].size()"
                    + " + 5 * #findings.?[severity.name() == 'LOW'].size()))")
    @Rule(id = "QS-4", text = "Blocking findings or scores below 50 yield RED",
            holds = "#result != null and (!(#result.blockingCount > 0 or #result.score < 50)"
                    + " or #result.light.name() == 'RED')")
    @Rule(id = "QS-5", text = "Non-blocking scores from 50 to 79 yield YELLOW, 80+ yield GREEN",
            holds = "#result != null and (#result.blockingCount > 0 or #result.score < 50"
                    + " or (#result.score < 80 ? #result.light.name() == 'YELLOW' : #result.light.name() == 'GREEN'))")
    QualityScore calculate(List<CheckFinding> findings);
}
