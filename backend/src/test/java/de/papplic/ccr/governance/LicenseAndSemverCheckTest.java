package de.papplic.ccr.governance;

import de.papplic.ccr.ai.AiModels.SemverAssessment;
import de.papplic.ccr.ai.LlmGateway;
import de.papplic.ccr.governance.GovernanceModels.CheckFinding;
import de.papplic.ccr.governance.GovernanceModels.CheckStatus;
import de.papplic.ccr.governance.GovernanceModels.SubmissionKind;
import de.papplic.ccr.governance.QualityChecks.CheckRunResult;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Pins the license and SemVer quality checks (pipeline stages LICENSE and SEMVER). */
class LicenseAndSemverCheckTest {

    private static final UUID TENANT = UUID.randomUUID();
    private static final UUID ACTOR = UUID.randomUUID();

    private final LlmGateway llm = mock(LlmGateway.class);

    private CheckRunResult license(Map<String, String> files) {
        return new LicenseCheck(new LicenseValidator()).run(files);
    }

    private CheckRunResult semver(SubmissionKind kind, String proposed, String base,
                                  Map<String, String> files, String diff) {
        return new SemverCheck(llm).run(TENANT, kind, proposed, base, ACTOR, files, diff);
    }

    private static List<String> rules(CheckRunResult r) {
        return r.findings().stream().map(CheckFinding::rule).toList();
    }

    private static String skillMd(String frontmatter) {
        return "---\nname: s\n" + frontmatter + "---\n# s\n";
    }

    // ---- License --------------------------------------------------------------

    @Test
    void noFilesPasses() {
        assertThat(license(Map.of()).status()).isEqualTo(CheckStatus.PASSED);
        assertThat(license(null).findings()).isEmpty();
    }

    @Test
    void permissiveFrontmatterLicenseWithAuthorPassesWithoutFindings() {
        CheckRunResult r = license(Map.of("SKILL.md", skillMd("license: MIT\nauthor: a@b.de\n")));
        assertThat(r.status()).isEqualTo(CheckStatus.PASSED);
        assertThat(r.findings()).isEmpty();
    }

    @Test
    void missingProvenanceAndLicenseAreNonBlockingLowFindings() {
        CheckRunResult r = license(Map.of("SKILL.md", skillMd("")));
        assertThat(r.status()).isEqualTo(CheckStatus.PASSED);
        assertThat(rules(r)).containsExactly("PROVENANCE_MISSING", "LICENSE_MISSING");
        assertThat(r.findings()).allSatisfy(f -> assertThat(f.blocking()).isFalse());
    }

    @Test
    void copyleftFrontmatterLicenseIsBlockingCritical() {
        CheckRunResult r = license(Map.of("SKILL.md", skillMd("license: GPL-3.0\norigin: x\n")));
        assertThat(r.status()).isEqualTo(CheckStatus.FAILED);
        assertThat(rules(r)).containsExactly("COPYLEFT_LICENSE_PROHIBITED");
        assertThat(r.findings().getFirst().path()).isEqualTo("SKILL.md");
    }

    @Test
    void unknownLicenseIsBlocking() {
        CheckRunResult r = license(Map.of("SKILL.md", skillMd("license: Proprietary-Foo\nsource: x\n")));
        assertThat(r.status()).isEqualTo(CheckStatus.FAILED);
        assertThat(rules(r)).containsExactly("UNRECOGNIZED_LICENSE");
    }

    @Test
    void licenseFileIsUsedWhenFrontmatterHasNone() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("SKILL.md", skillMd("author: a\n"));
        files.put("LICENSE", "SPDX-License-Identifier: Apache-2.0\n");
        assertThat(license(files).findings()).isEmpty();

        files.put("LICENSE", "                 GNU AFFERO GENERAL PUBLIC LICENSE\n");
        CheckRunResult agpl = license(files);
        assertThat(rules(agpl)).containsExactly("COPYLEFT_LICENSE_PROHIBITED");
        assertThat(agpl.findings().getFirst().path()).isEqualTo("LICENSE");
        assertThat(agpl.findings().getFirst().message()).contains("AGPL-3.0");
    }

    @Test
    void licenseFileTextIsRecognised() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("SKILL.md", skillMd("author: a\n"));
        files.put("LICENSE.md", "The MIT License\n\nCopyright ...");
        assertThat(license(files).findings()).isEmpty();
    }

    @Test
    void emptyLicenseFileCountsAsCustomAndBlocks() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("SKILL.md", skillMd("author: a\n"));
        files.put("COPYING.txt", "   ");
        CheckRunResult r = license(files);
        assertThat(rules(r)).containsExactly("UNRECOGNIZED_LICENSE");
        assertThat(r.findings().getFirst().message()).contains("CUSTOM");
    }

    // ---- SemVer ---------------------------------------------------------------

    @Test
    void invalidVersionFails() {
        CheckRunResult r = semver(SubmissionKind.NEW, "1.x", null, Map.of(), null);
        assertThat(r.status()).isEqualTo(CheckStatus.FAILED);
        assertThat(rules(r)).containsExactly("SEMVER_INVALID");
    }

    @Test
    void changelogWithoutVersionIsNonBlocking() {
        CheckRunResult r = semver(SubmissionKind.NEW, "1.0.0", null, Map.of("CHANGELOG.md", "## 0.9.0"), null);
        assertThat(r.status()).isEqualTo(CheckStatus.PASSED);
        assertThat(rules(r)).containsExactly("CHANGELOG_VERSION_MISSING");
    }

    @Test
    void updateMustIncreaseVersion() {
        CheckRunResult r = semver(SubmissionKind.UPDATE, "1.0.0", "1.0.0", Map.of(), "diff");
        assertThat(r.status()).isEqualTo(CheckStatus.FAILED);
        assertThat(rules(r)).containsExactly("SEMVER_NOT_INCREASED");
        verify(llm, never()).classifySemver(any());
    }

    @Test
    void llmExpectingMajorFlagsMinorBump() {
        when(llm.classifySemver(any())).thenReturn(new SemverAssessment("MAJOR", List.of("API entfernt")));
        CheckRunResult r = semver(SubmissionKind.UPDATE, "1.1.0", "1.0.0", Map.of(), "diff");
        assertThat(r.status()).isEqualTo(CheckStatus.FAILED);
        assertThat(rules(r)).containsExactly("SEMVER_MISMATCH");
        assertThat(r.findings().getFirst().message()).contains("MAJOR").contains("API entfernt");
    }

    @Test
    void llmExpectingMinorFlagsPatchButAcceptsMinor() {
        when(llm.classifySemver(any())).thenReturn(new SemverAssessment("MINOR", List.of("neu")));
        assertThat(rules(semver(SubmissionKind.UPDATE, "1.0.1", "1.0.0", Map.of(), "diff")))
                .containsExactly("SEMVER_MISMATCH");
        assertThat(semver(SubmissionKind.UPDATE, "1.1.0", "1.0.0", Map.of(), "diff").findings()).isEmpty();
    }

    @Test
    void llmFailureOrMissingDiffIsIgnored() {
        when(llm.classifySemver(any())).thenThrow(new IllegalStateException("down"));
        assertThat(semver(SubmissionKind.UPDATE, "1.0.1", "1.0.0", Map.of(), "diff").status())
                .isEqualTo(CheckStatus.PASSED);
        assertThat(semver(SubmissionKind.UPDATE, "2.0.0", "1.0.0", Map.of(), " ").findings()).isEmpty();
    }
}
