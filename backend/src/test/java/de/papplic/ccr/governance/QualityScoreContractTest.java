package de.papplic.ccr.governance;

import de.papplic.ccr.governance.GovernanceModels.CheckFinding;
import de.papplic.ccr.governance.GovernanceModels.FindingSeverity;
import de.papplic.ccr.governance.GovernanceModels.QualityScore;
import de.papplic.ccr.governance.GovernanceModels.TrafficLight;
import io.github.arnold1307.rulewright.ContractAutoConfiguration;
import io.github.arnold1307.rulewright.test.ContractApproval;
import io.github.arnold1307.rulewright.test.ContractTest;
import io.github.arnold1307.rulewright.test.TestValueSource;
import org.springframework.aop.framework.autoproxy.InfrastructureAdvisorAutoProxyCreator;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@SpringBootTest(classes = {QualityScoreContractTest.Config.class, QualityScoreCalculator.class})
class QualityScoreContractTest {

    private static final UUID RUN_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @TestConfiguration(proxyBeanMethods = false)
    @Import(ContractAutoConfiguration.class)
    static class Config {
        @Bean
        static InfrastructureAdvisorAutoProxyCreator rulewrightAutoProxyCreator() {
            var creator = new InfrastructureAdvisorAutoProxyCreator();
            creator.setProxyTargetClass(true);
            return creator;
        }

        /** Negative example: ignores blocking findings when assigning the traffic light. */
        @Bean(defaultCandidate = false)
        QualityScoreContract ignoresBlockingFlag(QualityScoreCalculator delegate) {
            return findings -> {
                QualityScore base = delegate.calculate(findings);
                TrafficLight light = base.score() < 50 ? TrafficLight.RED
                        : base.score() < 80 ? TrafficLight.YELLOW : TrafficLight.GREEN;
                return new QualityScore(base.score(), light, base.blockingCount(), base.findingCount());
            };
        }
    }

    @TestValueSource
    List<CheckFinding> findings() {
        List<CheckFinding> items = new ArrayList<>();
        for (FindingSeverity severity : FindingSeverity.values()) {
            for (boolean blocking : List.of(false, true)) {
                items.add(new CheckFinding(UUID.randomUUID(), RUN_ID, severity, blocking,
                        "SKILL.md", 1, "rule-" + severity, "message", "suggestion", null));
            }
        }
        return items;
    }

    @ContractApproval(QualityScoreContract.class)
    void contractIsApproved() {}

    @ContractTest(value = QualityScoreContract.class, bean = "qualityScoreCalculator")
    void qualityScoreKeepsContract() {}

    @ContractTest(value = QualityScoreContract.class, bean = "ignoresBlockingFlag", expectViolation = true)
    void contractDetectsIgnoredBlockingFlag() {}
}
