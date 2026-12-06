package de.papplic.ccr.governance;

import de.papplic.ccr.ai.AiModels.SemverAssessment;
import de.papplic.ccr.ai.AiModels.SemverRequest;
import de.papplic.ccr.ai.LlmGateway;
import de.papplic.ccr.common.SemVer;
import de.papplic.ccr.governance.GovernanceModels.CheckFinding;
import de.papplic.ccr.governance.GovernanceModels.CheckStatus;
import de.papplic.ccr.governance.GovernanceModels.FindingSeverity;
import de.papplic.ccr.governance.GovernanceModels.SubmissionKind;
import de.papplic.ccr.governance.QualityChecks.CheckRunResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pipeline stage SEMVER: valid version, CHANGELOG entry (non-blocking), a real increase over the
 * base version for updates, and, when a diff exists, the LLM's expected bump. LLM errors are ignored.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SemverCheck {

    private final LlmGateway llm;

    public CheckRunResult run(UUID tenantId, SubmissionKind kind, String proposedVersion, String baseVersion,
                                    UUID actorId, Map<String, String> files, String diff) {
        List<CheckFinding> findings = new ArrayList<>();

        SemVer proposed;
        try {
            proposed = SemVer.parse(proposedVersion);
        } catch (Exception e) {
            findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.HIGH, true,
                    null, null, "SEMVER_INVALID", "Ungültige SemVer-Version: " + proposedVersion, null, null));
            return new CheckRunResult(CheckStatus.FAILED, findings);
        }

        String changelog = files != null ? files.get("CHANGELOG.md") : null;
        if (changelog != null && !changelog.contains(proposedVersion)) {
            findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.MEDIUM, false,
                    "CHANGELOG.md", null, "CHANGELOG_VERSION_MISSING",
                    "CHANGELOG.md enthält keinen Abschnitt für die vorgeschlagene Version " + proposedVersion,
                    "Fügen Sie einen Versionsabschnitt '## " + proposedVersion + "' in die CHANGELOG.md ein.", null));
        }

        if (kind == SubmissionKind.UPDATE && baseVersion != null && !baseVersion.isBlank()) {
            try {
                SemVer base = SemVer.parse(baseVersion);
                if (proposed.compareTo(base) <= 0) {
                    findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.HIGH, true,
                            null, null, "SEMVER_NOT_INCREASED",
                            "Vorgeschlagene Version " + proposed + " muss höher sein als Basisversion " + base, null, null));
                } else if (diff != null && !diff.isBlank()) {
                    String declaredBump = proposed.major() > base.major() ? "MAJOR"
                            : proposed.minor() > base.minor() ? "MINOR" : "PATCH";
                    try {
                        SemverAssessment assessment = llm.classifySemver(
                                new SemverRequest(tenantId, actorId, baseVersion, proposedVersion, diff));
                        if (assessment != null) {
                            String expected = assessment.expected();
                            if ("MAJOR".equals(expected) && !"MAJOR".equals(declaredBump)) {
                                findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.HIGH, true,
                                        null, null, "SEMVER_MISMATCH",
                                        "Änderung erfordert einen MAJOR-Versionssprung (deklariert: " + declaredBump + "). Gründe: "
                                                + String.join(", ", assessment.reasons()), null, null));
                            } else if ("MINOR".equals(expected) && "PATCH".equals(declaredBump)) {
                                findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.HIGH, true,
                                        null, null, "SEMVER_MISMATCH",
                                        "Änderung erfordert einen MINOR-Versionssprung (deklariert: PATCH). Gründe: "
                                                + String.join(", ", assessment.reasons()), null, null));
                            }
                        }
                    } catch (Exception e) {
                        log.warn("Semver classification via LLM failed: {}", e.getMessage());
                    }
                }
            } catch (Exception e) {
                log.warn("Failed to parse base version '{}': {}", baseVersion, e.getMessage());
            }
        }

        boolean hasBlocking = findings.stream().anyMatch(CheckFinding::blocking);
        return new CheckRunResult(hasBlocking ? CheckStatus.FAILED : CheckStatus.PASSED, findings);
    }
}
