package de.papplic.ccr.governance;

import de.papplic.ccr.common.RuleViolationException;
import de.papplic.ccr.governance.GovernanceModels.CheckFinding;
import de.papplic.ccr.skillcatalog.DirectPublishGate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
class SecurityDirectPublishGate implements DirectPublishGate {

    private final QualityChecks checks;

    @Override
    public void requireNoBlockingFindings(Map<String, String> files) {
        String blocking = checks.runSecurity(files).findings().stream()
                .filter(CheckFinding::blocking)
                .map(f -> f.path() + ":" + f.line() + " " + f.message())
                .collect(Collectors.joining("; "));
        if (!blocking.isEmpty()) {
            throw new RuleViolationException("SECURITY_FINDINGS_BLOCKING", "Veröffentlichung blockiert: " + blocking);
        }
    }
}
