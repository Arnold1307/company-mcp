package de.papplic.ccr.governance;

import de.papplic.ccr.governance.GovernanceModels.CheckFinding;
import de.papplic.ccr.governance.GovernanceModels.CheckStatus;
import de.papplic.ccr.governance.GovernanceModels.FindingSeverity;
import de.papplic.ccr.governance.QualityChecks.CheckRunResult;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pipeline stage LICENSE: provenance in the frontmatter (non-blocking) and the skill's license,
 * taken from the frontmatter or a LICENSE/COPYING file. Copyleft and unknown licenses block.
 */
@Component
@RequiredArgsConstructor
public class LicenseCheck {

    private static final Pattern SPDX_PATTERN = Pattern.compile(
            "SPDX-License-Identifier:\\s*([A-Za-z0-9.\\-+]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern LICENSE_FILENAME_PATTERN = Pattern.compile("(?i)^(licen[sc]e|copying)(\\.(md|txt))?$");

    private final LicenseValidator licenseValidator;

    public CheckRunResult run(Map<String, String> files) {
        List<CheckFinding> findings = new ArrayList<>();
        if (files == null || files.isEmpty()) {
            return new CheckRunResult(CheckStatus.PASSED, findings);
        }

        String skillMdContent = files.get("SKILL.md");
        Map<String, Object> frontmatter = skillMdContent != null ? SkillFrontmatter.parse(skillMdContent) : Collections.emptyMap();

        boolean hasProvenance = frontmatter.containsKey("origin")
                || frontmatter.containsKey("repository")
                || frontmatter.containsKey("source")
                || frontmatter.containsKey("author")
                || frontmatter.containsKey("upstream");

        if (!hasProvenance) {
            findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.LOW, false,
                    "SKILL.md", 1, "PROVENANCE_MISSING",
                    "Keine Herkunftsangabe (author, origin, repository oder source) im Frontmatter gefunden.",
                    "Fügen Sie im Frontmatter mindestens ein Herkunftsattribut (z. B. 'author' oder 'origin') hinzu.", null));
        }

        String detectedLicense = null;
        String licenseSourceFile = "SKILL.md";

        Object frontmatterLicense = frontmatter.get("license");
        if (frontmatterLicense != null && !frontmatterLicense.toString().isBlank()) {
            detectedLicense = frontmatterLicense.toString().trim();
        } else {
            for (var entry : files.entrySet()) {
                String filename = entry.getKey();
                if (LICENSE_FILENAME_PATTERN.matcher(filename).matches()) {
                    String fileLicense = extractLicenseFromFile(entry.getValue());
                    if (fileLicense != null && !fileLicense.isBlank()) {
                        detectedLicense = fileLicense;
                        licenseSourceFile = filename;
                        break;
                    } else {
                        detectedLicense = "CUSTOM";
                        licenseSourceFile = filename;
                    }
                }
            }
        }

        if (detectedLicense == null) {
            findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.LOW, false,
                    "SKILL.md", null, "LICENSE_MISSING",
                    "Keine Lizenz im Frontmatter ('license') oder als LICENSE-Datei angegeben.",
                    "Geben Sie eine zulässige Open-Source-Lizenz (z. B. MIT, Apache-2.0, BSD-3-Clause, ISC) an.", null));
        } else if (licenseValidator.isCopyleft(detectedLicense)) {
            findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.CRITICAL, true,
                    licenseSourceFile, null, "COPYLEFT_LICENSE_PROHIBITED",
                    "Copyleft-Lizenz '" + detectedLicense + "' ist nicht zulässig.",
                    "Ersetzen Sie die Copyleft-Lizenz durch eine zulässige permissive Lizenz wie MIT oder Apache-2.0.", null));
        } else if (!licenseValidator.isAllowed(detectedLicense)) {
            findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.HIGH, true,
                    licenseSourceFile, null, "UNRECOGNIZED_LICENSE",
                    "Nicht zulässige oder unbekannte Lizenz: '" + detectedLicense + "'.",
                    "Zulässig sind permissive Lizenzen wie MIT, Apache-2.0, BSD-2-Clause, BSD-3-Clause, ISC.", null));
        }

        boolean hasBlocking = findings.stream().anyMatch(CheckFinding::blocking);
        return new CheckRunResult(hasBlocking ? CheckStatus.FAILED : CheckStatus.PASSED, findings);
    }

    private String extractLicenseFromFile(String content) {
        if (content == null || content.isBlank()) return null;
        Matcher spdxMatcher = SPDX_PATTERN.matcher(content);
        if (spdxMatcher.find()) return spdxMatcher.group(1).trim();

        String upper = content.toUpperCase(Locale.ROOT);
        if (upper.contains("APACHE LICENSE") && (upper.contains("VERSION 2.0") || upper.contains("2.0"))) return "Apache-2.0";
        if (upper.contains("MIT LICENSE") || upper.contains("THE MIT LICENSE")) return "MIT";
        if (upper.contains("GNU GENERAL PUBLIC LICENSE") || upper.contains("GENERAL PUBLIC LICENSE")) {
            if (upper.contains("AFFERO")) return "AGPL-3.0";
            if (upper.contains("LESSER")) return "LGPL-3.0";
            return "GPL-3.0";
        }
        if (upper.contains("BSD 2-CLAUSE") || upper.contains("2-CLAUSE BSD")) return "BSD-2-Clause";
        if (upper.contains("BSD 3-CLAUSE") || upper.contains("3-CLAUSE BSD")) return "BSD-3-Clause";
        if (upper.contains("ISC LICENSE")) return "ISC";

        for (String line : content.split("\\r?\\n", -1)) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && trimmed.length() < 50) return trimmed;
        }
        return null;
    }
}
