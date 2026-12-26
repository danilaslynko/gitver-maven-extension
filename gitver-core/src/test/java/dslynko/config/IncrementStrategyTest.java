package dslynko.config;

import com.github.zafarkhaja.semver.Version;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import dslynko.utils.Git;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IncrementStrategyTest {

    @Mock
    private Git git;

    @Test
    void shouldIncrementPatchVersion() {
        Version version = Version.of(1, 2, 3);
        Version result = IncrementStrategy.PATCH.increment(git, null, version);
        assertThat(result).isEqualTo(Version.of(1, 2, 4));
    }

    @Test
    void shouldIncrementMinorVersion() {
        Version version = Version.of(1, 2, 3);
        Version result = IncrementStrategy.MINOR.increment(git, null, version);
        assertThat(result).isEqualTo(Version.of(1, 3, 0));
    }

    @Test
    void shouldIncrementMajorVersion() {
        Version version = Version.of(1, 2, 3);
        Version result = IncrementStrategy.MAJOR.increment(git, null, version);
        assertThat(result).isEqualTo(Version.of(2, 0, 0));
    }

    @Test
    void shouldIncrementPreReleaseVersion() {
        Version version = Version.of(1, 2, 3, "beta");
        Version result = IncrementStrategy.PRERELEASE.increment(git, null, version, "beta.2");
        assertThat(result.toString()).isEqualTo("1.2.3-beta.2");
    }

    @Test
    void shouldIncrementPatchWithCommitDistance() {
        Version version = Version.of(1, 2, 3);
        when(git.executeAndGetOutput("rev-list", "--count", "abc123..HEAD")).thenReturn("5");
        Version result = IncrementStrategy.PATCH_COMMIT_DISTANCE.increment(git, "abc123", version);
        assertThat(result).isEqualTo(Version.of(1, 2, 8)); // 3 + 5
    }

    @Test
    void shouldIncrementMinorWithCommitDistance() {
        Version version = Version.of(1, 2, 3);
        when(git.executeAndGetOutput("rev-list", "--count", "abc123..HEAD")).thenReturn("3");
        Version result = IncrementStrategy.MINOR_COMMIT_DISTANCE.increment(git, "abc123", version);
        assertThat(result).isEqualTo(Version.of(1, 5, 0)); // 2 + 3
    }

    @Test
    void shouldIncrementMajorWithCommitDistance() {
        Version version = Version.of(1, 2, 3);
        when(git.executeAndGetOutput("rev-list", "--count", "abc123..HEAD")).thenReturn("2");
        Version result = IncrementStrategy.MAJOR_COMMIT_DISTANCE.increment(git, "abc123", version);
        assertThat(result).isEqualTo(Version.of(3, 0, 0)); // 1 + 2
    }

    @Test
    void shouldHandleZeroCommitDistance() {
        Version version = Version.of(1, 2, 3);
        when(git.executeAndGetOutput("rev-list", "--count", "abc123..HEAD")).thenReturn("0");
        Version result = IncrementStrategy.PATCH_COMMIT_DISTANCE.increment(git, "abc123", version);
        assertThat(result).isEqualTo(Version.of(1, 2, 3));
    }

    @Test
    void shouldHandleEmptyCommitDistanceOutput() {
        Version version = Version.of(1, 2, 3);
        when(git.executeAndGetOutput("rev-list", "--count", "abc123..HEAD")).thenReturn("");
        Version result = IncrementStrategy.PATCH_COMMIT_DISTANCE.increment(git, "abc123", version);
        assertThat(result).isEqualTo(Version.of(1, 2, 3));
    }

    @Test
    void shouldHandleNullCommitDistanceOutput() {
        Version version = Version.of(1, 2, 3);
        when(git.executeAndGetOutput("rev-list", "--count", "abc123..HEAD")).thenReturn(null);
        Version result = IncrementStrategy.PATCH_COMMIT_DISTANCE.increment(git, "abc123", version);
        assertThat(result).isEqualTo(Version.of(1, 2, 3));
    }

    @Test
    void shouldUseHeadWhenTaggedCommitIsNull() {
        Version version = Version.of(1, 2, 3);
        when(git.executeAndGetOutput("rev-list", "--count", "HEAD")).thenReturn("10");
        Version result = IncrementStrategy.PATCH_COMMIT_DISTANCE.increment(git, null, version);
        assertThat(result).isEqualTo(Version.of(1, 2, 13)); // 3 + 10
        verify(git).executeAndGetOutput("rev-list", "--count", "HEAD");
    }

    @Test
    void shouldUseHeadWhenTaggedCommitIsEmpty() {
        Version version = Version.of(1, 2, 3);
        when(git.executeAndGetOutput("rev-list", "--count", "HEAD")).thenReturn("7");
        Version result = IncrementStrategy.PATCH_COMMIT_DISTANCE.increment(git, "", version);
        assertThat(result).isEqualTo(Version.of(1, 2, 10)); // 3 + 7
        verify(git).executeAndGetOutput("rev-list", "--count", "HEAD");
    }

    @ParameterizedTest
    @CsvSource({
            "PATCH, '1.2.3', '1.2.4'",
            "MINOR, '1.2.3', '1.3.0'",
            "MAJOR, '1.2.3', '2.0.0'",
            "PATCH, '0.0.1', '0.0.2'",
            "MINOR, '0.1.0', '0.2.0'",
            "MAJOR, '1.0.0', '2.0.0'"
    })
    void shouldIncrementVersionCorrectly(IncrementStrategy strategy, String inputVersion, String expectedVersion) {
        Version version = Version.parse(inputVersion);
        Version result = strategy.increment(git, null, version);
        assertThat(result.toString()).isEqualTo(expectedVersion);
    }

    @Test
    void shouldIncrementVersionWithPreRelease() {
        Version version = Version.of(1, 2, 3);
        Version result = IncrementStrategy.PATCH.increment(git, null, version, "SNAPSHOT");
        assertThat(result.toString()).isEqualTo("1.2.4-SNAPSHOT");
    }

    @Test
    void shouldIncrementVersionWithMultiplePreReleaseIdentifiers() {
        Version version = Version.of(1, 2, 3);
        Version result = IncrementStrategy.MINOR.increment(git, null, version, "alpha", "1");
        assertThat(result.toString()).isEqualTo("1.3.0-alpha.1");
    }
}
