package de.papplic.ccr.governance;

import de.papplic.ccr.governance.GovernanceModels.CheckFinding;
import de.papplic.ccr.governance.GovernanceModels.QualityScore;
import de.papplic.ccr.governance.GovernanceModels.TrafficLight;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class QualityScoreCalculator implements QualityScoreContract {

    @Override
    public QualityScore calculate(List<CheckFinding> findings) {
        int deductions = 0;
        int blockingCount = 0;

        for (CheckFinding f : findings) {
            if (f.blocking()) {
                blockingCount++;
            }
            switch (f.severity()) {
                case CRITICAL -> deductions += 40;
                case HIGH -> deductions += 20;
                case MEDIUM -> deductions += 10;
                case LOW -> deductions += 5;
                case INFO -> {}
            }
        }

        int score = Math.max(0, Math.min(100, 100 - deductions));
        TrafficLight light;
        if (blockingCount > 0 || score < 50) {
            light = TrafficLight.RED;
        } else if (score < 80) {
            light = TrafficLight.YELLOW;
        } else {
            light = TrafficLight.GREEN;
        }

        return new QualityScore(score, light, blockingCount, findings.size());
    }
}
