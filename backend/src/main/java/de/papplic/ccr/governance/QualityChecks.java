package de.papplic.ccr.governance;

import de.papplic.ccr.ai.AiModels.AiFinding;
import de.papplic.ccr.ai.AiModels.ReviewRequest;
import de.papplic.ccr.ai.AiModels.ReviewResult;
import de.papplic.ccr.ai.AiModels.SemverAssessment;
import de.papplic.ccr.ai.AiModels.SemverRequest;
import de.papplic.ccr.ai.LlmGateway;
import de.papplic.ccr.common.SemVer;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.governance.GovernanceModels.CheckFinding;
import de.papplic.ccr.governance.GovernanceModels.CheckStatus;
import de.papplic.ccr.governance.GovernanceModels.FindingSeverity;
import de.papplic.ccr.governance.GovernanceModels.SubmissionKind;
import de.papplic.ccr.skillcatalog.SemanticEmbeddingIndexer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
@Slf4j
public class QualityChecks {

    public record CheckRunResult(CheckStatus status, List<CheckFinding> findings) {}

    private static final Set<String> FORBIDDEN_EXTENSIONS = Set.of(
            ".exe", ".dll", ".so", ".bin", ".jar", ".war", ".zip", ".tar", ".gz", ".7z", ".iso", ".class"
    );

    private static final Pattern SECRET_PATTERN = Pattern.compile(
            "(?i)(sk-[a-z0-9_\\-]{20,}|ghp_[a-z0-9]{20,}|AKIA[0-9A-Z]{16}|-----BEGIN [A-Z ]*PRIVATE KEY-----|xox[baprs]-[0-9a-zA-Z]{10,})");
    private static final Pattern BIDI_PATTERN = Pattern.compile("[\u202A-\u202E\u2066-\u2069\u200E\u200F\u061C]");
    private static final Pattern UNSAFE_CMD_PATTERN = Pattern.compile("(?i)(curl|wget)\\s+[^|\\n\\r]+?\\|\\s*(ba)?sh");
    private static final Pattern DESTRUCTIVE_CMD_PATTERN = Pattern.compile("(?i)rm\\s+-rf\\s+/(?:\\s|$|\\*)");

    private static final Pattern SPDX_PATTERN = Pattern.compile(
            "SPDX-License-Identifier:\\s*([A-Za-z0-9.\\-+]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern LICENSE_FILENAME_PATTERN = Pattern.compile("(?i)^(licen[sc]e|copying)(\\.(md|txt))?$");

    private final LicenseValidator licenseValidator;
    private final LlmGateway llm;
    private final SemanticEmbeddingIndexer embeddingIndexer;
    private final JdbcClient jdbc;
    private final TenantTx tenantTx;

    public CheckRunResult runValidate(String skillName, Map<String, String> files) {
        List<CheckFinding> findings = new ArrayList<>();

        if (files == null || files.isEmpty()) {
            findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.CRITICAL, true,
                    "SKILL.md", 1, "SKILL_MD_REQUIRED", "Die Datei SKILL.md ist erforderlich.", null, null));
            return new CheckRunResult(CheckStatus.FAILED, findings);
        }

        if (!files.containsKey("SKILL.md") || files.get("SKILL.md") == null) {
            findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.CRITICAL, true,
                    "SKILL.md", 1, "SKILL_MD_REQUIRED", "Die Datei SKILL.md ist erforderlich.", null, null));
        } else {
            validateSkillMd(skillName, files.get("SKILL.md"), findings);
        }

        if (!files.containsKey("CHANGELOG.md") || files.get("CHANGELOG.md") == null || files.get("CHANGELOG.md").isBlank()) {
            findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.HIGH, true,
                    "CHANGELOG.md", null, "CHANGELOG_MISSING", "Pflichtdatei CHANGELOG.md fehlt oder ist leer.",
                    "Legen Sie eine CHANGELOG.md mit einer Übersicht der Versionen an.", null));
        }

        for (var entry : files.entrySet()) {
            String path = entry.getKey();
            String content = entry.getValue() != null ? entry.getValue() : "";
            long size = content.getBytes(StandardCharsets.UTF_8).length;
            if (size > 2L * 1024 * 1024) {
                findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.CRITICAL, true,
                        path, null, "FILE_TOO_LARGE", "Datei überschreitet die Maximalgröße von 2 MB.", null, null));
            }
            String lower = path.toLowerCase(Locale.ROOT);
            for (String ext : FORBIDDEN_EXTENSIONS) {
                if (lower.endsWith(ext)) {
                    findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.CRITICAL, true,
                            path, null, "FORBIDDEN_FILE_TYPE", "Dateityp '" + ext + "' ist nicht erlaubt.", null, null));
                    break;
                }
            }
        }

        boolean hasBlocking = findings.stream().anyMatch(CheckFinding::blocking);
        return new CheckRunResult(hasBlocking ? CheckStatus.FAILED : CheckStatus.PASSED, findings);
    }

    public CheckRunResult runSecurity(Map<String, String> files) {
        List<CheckFinding> findings = new ArrayList<>();
        if (files == null || files.isEmpty()) {
            return new CheckRunResult(CheckStatus.PASSED, findings);
        }

        for (var entry : files.entrySet()) {
            String path = entry.getKey();
            String content = entry.getValue() != null ? entry.getValue() : "";
            String[] lines = content.split("\r?\n", -1);

            for (int i = 0; i < lines.length; i++) {
                String line = lines[i];
                int lineNum = i + 1;

                Matcher sm = SECRET_PATTERN.matcher(line);
                if (sm.find()) {
                    findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.CRITICAL, true,
                            path, lineNum, "SECRET_DETECTED",
                            "Potenzielles Secret oder Token entdeckt: " + maskSecret(sm.group(1)),
                            "Entfernen Sie Secrets und verwenden Sie stattdessen Umgebungsvariablen oder Platzhalter.", null));
                }

                if (BIDI_PATTERN.matcher(line).find()) {
                    findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.CRITICAL, true,
                            path, lineNum, "BIDI_UNICODE_DETECTED",
                            "Unsichtbares oder bidirektionales Unicode-Steuerzeichen entdeckt (Trojan-Source-Risiko).",
                            "Entfernen Sie unsichtbare oder bidirektionale Unicode-Steuerzeichen.", null));
                }

                if (UNSAFE_CMD_PATTERN.matcher(line).find()) {
                    findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.HIGH, true,
                            path, lineNum, "UNSAFE_COMMAND",
                            "Unsichere Remote-Befehlsausführung via 'curl/wget | sh' entdeckt.",
                            "Laden Sie Skripte vor der Ausführung herunter und verifizieren Sie diese separat.", null));
                }

                if (DESTRUCTIVE_CMD_PATTERN.matcher(line).find()) {
                    findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.CRITICAL, true,
                            path, lineNum, "DESTRUCTIVE_COMMAND",
                            "Potenziell destruktiver Befehl entdeckt.",
                            "Verwenden Sie keine systemweiten Löschbefehle in Skills.", null));
                }
            }
        }

        boolean hasBlocking = findings.stream().anyMatch(CheckFinding::blocking);
        return new CheckRunResult(hasBlocking ? CheckStatus.FAILED : CheckStatus.PASSED, findings);
    }

    public CheckRunResult runLicense(Map<String, String> files) {
        List<CheckFinding> findings = new ArrayList<>();
        if (files == null || files.isEmpty()) {
            return new CheckRunResult(CheckStatus.PASSED, findings);
        }

        String skillMdContent = files.get("SKILL.md");
        Map<String, Object> frontmatter = skillMdContent != null ? parseFrontmatter(skillMdContent) : Collections.emptyMap();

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

    public CheckRunResult runAiReview(UUID tenantId, UUID actorId, String skillName,
                                      Map<String, String> files, Map<String, String> baseFiles) {
        try {
            ReviewResult result = llm.reviewSkill(new ReviewRequest(tenantId, actorId, skillName, files, baseFiles));
            List<CheckFinding> findings = new ArrayList<>();
            if (result != null && result.findings() != null) {
                for (AiFinding f : result.findings()) {
                    FindingSeverity sev = FindingSeverity.INFO;
                    try {
                        sev = FindingSeverity.valueOf(f.severity().toUpperCase(Locale.ROOT));
                    } catch (Exception ignored) {}
                    findings.add(new CheckFinding(
                            UUID.randomUUID(), null, sev, false,
                            f.path(), f.line(), f.rule(), f.message(), f.suggestion(), null));
                }
            }
            return new CheckRunResult(CheckStatus.PASSED, findings);
        } catch (Exception e) {
            log.warn("AI review check failed/unavailable for skill '{}': {}", skillName, e.getMessage());
            return new CheckRunResult(CheckStatus.UNAVAILABLE, List.of());
        }
    }

    public CheckRunResult runSemver(UUID tenantId, SubmissionKind kind, String proposedVersion, String baseVersion,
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

    public CheckRunResult runDuplicates(UUID tenantId, String skillName, Map<String, String> files) {
        List<CheckFinding> findings = new ArrayList<>();
        if (files == null || !files.containsKey("SKILL.md")) {
            return new CheckRunResult(CheckStatus.PASSED, findings);
        }

        String skillMd = files.get("SKILL.md");
        String desc = extractDescription(skillMd);
        if (desc == null || desc.isBlank()) {
            desc = skillMd.length() > 500 ? skillMd.substring(0, 500) : skillMd;
        }
        final String queryDesc = desc;

        try {
            tenantTx.runVoid(tenantId, () -> {
                LinkedHashMap<UUID, Double> nearest = embeddingIndexer.nearestSkills(tenantId, queryDesc, 5);
                for (var entry : nearest.entrySet()) {
                    if (entry.getValue() < 0.85) continue;
                    UUID matchedId = entry.getKey();
                    String matchedName = jdbc.sql("select name from skill where id = ?")
                            .param(matchedId).query(String.class).optional().orElse(null);
                    if (matchedName != null && !matchedName.equals(skillName)) {
                        findings.add(new CheckFinding(
                                UUID.randomUUID(), null, FindingSeverity.LOW, false,
                                "SKILL.md", null, "DUPLICATE_SUSPECT",
                                "Mögliches Duplikat: Hohe Ähnlichkeit zu bestehendem Skill '" + matchedName + "'.",
                                "Prüfen Sie, ob Sie den bestehenden Skill erweitern oder beitragen möchten.",
                                matchedId));
                        if (findings.size() >= 3) break;
                    }
                }
            });
        } catch (Exception ex) {
            log.debug("Duplicates check skipped or failed: {}", ex.getMessage());
        }

        return new CheckRunResult(CheckStatus.PASSED, findings);
    }

    private void validateSkillMd(String expectedSkillName, String content, List<CheckFinding> findings) {
        String trimmed = content.stripLeading();
        String[] lines = content.split("\r?\n", -1);

        if (lines.length > 500) {
            findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.HIGH, true,
                    "SKILL.md", 501, "SKILL_TOO_LONG",
                    "SKILL.md darf höchstens 500 Zeilen umfassen (aktuell " + lines.length + " Zeilen).", null, null));
        }

        if (!trimmed.startsWith("---")) {
            findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.CRITICAL, true,
                    "SKILL.md", 1, "FRONTMATTER_MISSING",
                    "YAML-Frontmatter fehlt (Datei muss mit '---' beginnen).",
                    "Fügen Sie am Anfang der SKILL.md ein YAML-Frontmatter mit 'name' und 'description' ein.", null));
            return;
        }

        int closingIndex = -1;
        for (int i = 1; i < lines.length; i++) {
            if (lines[i].trim().equals("---")) {
                closingIndex = i;
                break;
            }
        }
        if (closingIndex == -1) {
            findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.CRITICAL, true,
                    "SKILL.md", 1, "FRONTMATTER_MISSING",
                    "YAML-Frontmatter nicht abgeschlossen (zweites '---' fehlt).", null, null));
            return;
        }

        StringBuilder yamlText = new StringBuilder();
        for (int i = 1; i < closingIndex; i++) {
            yamlText.append(lines[i]).append("\n");
        }

        try {
            Object parsed = new Yaml().load(yamlText.toString());
            if (!(parsed instanceof Map<?, ?> map)) {
                findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.CRITICAL, true,
                        "SKILL.md", 1, "FRONTMATTER_INVALID",
                        "YAML-Frontmatter muss ein Schlüssel-Wert-Objekt sein.", null, null));
                return;
            }

            Object nameObj = map.get("name");
            if (nameObj == null || nameObj.toString().isBlank()) {
                findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.CRITICAL, true,
                        "SKILL.md", 1, "FRONTMATTER_INVALID",
                        "Pflichtattribut 'name' im Frontmatter fehlt.", null, null));
            } else {
                String name = nameObj.toString().trim();
                if (!name.matches("^[a-z0-9]+(-[a-z0-9]+)*$") || name.length() > 64) {
                    findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.HIGH, true,
                            "SKILL.md", 2, "NAME_INVALID",
                            "Skill-Name muss Kebab-Case sein und höchstens 64 Zeichen lang.", null, null));
                }
                if (expectedSkillName != null && !expectedSkillName.isBlank() && !name.equals(expectedSkillName)) {
                    findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.HIGH, true,
                            "SKILL.md", 2, "NAME_MISMATCH",
                            "Name im Frontmatter ('" + name + "') stimmt nicht mit Skill-Name ('" + expectedSkillName + "') überein.", null, null));
                }
            }

            Object descObj = map.get("description");
            if (descObj == null || descObj.toString().isBlank()) {
                findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.HIGH, true,
                        "SKILL.md", 1, "DESCRIPTION_MISSING",
                        "Pflichtattribut 'description' im Frontmatter fehlt.", null, null));
            } else if (descObj.toString().trim().length() > 1024) {
                findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.HIGH, true,
                        "SKILL.md", 1, "DESCRIPTION_TOO_LONG",
                        "Beschreibung darf höchstens 1024 Zeichen umfassen.", null, null));
            }
        } catch (Exception ex) {
            findings.add(new CheckFinding(UUID.randomUUID(), null, FindingSeverity.CRITICAL, true,
                    "SKILL.md", 1, "FRONTMATTER_INVALID",
                    "YAML-Frontmatter ist fehlerhaft: " + ex.getMessage(), null, null));
        }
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

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parseFrontmatter(String content) {
        if (content == null || !content.stripLeading().startsWith("---")) return Collections.emptyMap();
        String[] lines = content.split("\\r?\\n", -1);
        int closing = -1;
        for (int i = 1; i < lines.length; i++) {
            if (lines[i].trim().equals("---")) {
                closing = i;
                break;
            }
        }
        if (closing == -1) return Collections.emptyMap();
        StringBuilder yamlText = new StringBuilder();
        for (int i = 1; i < closing; i++) yamlText.append(lines[i]).append("\n");
        try {
            Object parsed = new Yaml().load(yamlText.toString());
            if (parsed instanceof Map<?, ?> map) return (Map<String, Object>) map;
        } catch (Exception ignored) {}
        return Collections.emptyMap();
    }

    private static String extractDescription(String skillMd) {
        Object desc = parseFrontmatter(skillMd).get("description");
        return desc != null ? desc.toString().trim() : null;
    }

    private static String maskSecret(String secret) {
        if (secret.length() <= 8) return "****";
        return secret.substring(0, 4) + "..." + secret.substring(secret.length() - 4);
    }
}
