package de.papplic.ccr.discover;

import de.papplic.ccr.common.BadInputException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RepoPathValidatorTest {

    @Test
    void acceptsValidRepositoryNamesAndPaths() {
        assertThat(RepoPathValidator.requireSafeFullName("anthropics/skills")).isEqualTo("anthropics/skills");
        assertThat(RepoPathValidator.requireSafeFullName("my-org/team/repo_1.0")).isEqualTo("my-org/team/repo_1.0");
        assertThat(RepoPathValidator.requireSafeRepoPath("skills/spring-boot/SKILL.md"))
                .isEqualTo("skills/spring-boot/SKILL.md");
    }

    @Test
    void rejectsTraversalAndSsrfLikeRepoNames() {
        assertThatThrownBy(() -> RepoPathValidator.requireSafeFullName(null))
                .isInstanceOf(BadInputException.class);
        assertThatThrownBy(() -> RepoPathValidator.requireSafeFullName("single-segment"))
                .isInstanceOf(BadInputException.class);
        assertThatThrownBy(() -> RepoPathValidator.requireSafeFullName("org/../etc"))
                .isInstanceOf(BadInputException.class);
        assertThatThrownBy(() -> RepoPathValidator.requireSafeFullName("http://169.254.169.254/latest/meta-data"))
                .isInstanceOf(BadInputException.class);
        assertThatThrownBy(() -> RepoPathValidator.requireSafeFullName("org/repo?token=secret"))
                .isInstanceOf(BadInputException.class);
    }

    @Test
    void rejectsAbsoluteBackslashControlCharsAndDotDotPaths() {
        assertThatThrownBy(() -> RepoPathValidator.requireSafeRepoPath(""))
                .isInstanceOf(BadInputException.class);
        assertThatThrownBy(() -> RepoPathValidator.requireSafeRepoPath("/etc/passwd"))
                .isInstanceOf(BadInputException.class);
        assertThatThrownBy(() -> RepoPathValidator.requireSafeRepoPath("skills\\..\\secret.md"))
                .isInstanceOf(BadInputException.class);
        assertThatThrownBy(() -> RepoPathValidator.requireSafeRepoPath("skills/../secret.md"))
                .isInstanceOf(BadInputException.class);
        assertThatThrownBy(() -> RepoPathValidator.requireSafeRepoPath("skills/bad\u0000.md"))
                .isInstanceOf(BadInputException.class);
    }
}
