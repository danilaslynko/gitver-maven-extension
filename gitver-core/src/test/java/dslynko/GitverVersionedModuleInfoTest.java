package dslynko;

import com.github.zafarkhaja.semver.Version;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GitverVersionedModuleInfoTest {

    @Test
    void shouldCreateVersionPlaceholders() {
        Version version = Version.of(1, 2, 3, "SNAPSHOT", "alpha.123");
        Map<String, Object> placeholders = GitverVersionedModuleInfo.getVersionPlaceholders(version);
        assertThat(placeholders)
                .containsEntry("version", "1.2.3-SNAPSHOT+alpha.123")
                .containsEntry("project.version", "1.2.3-SNAPSHOT+alpha.123")
                .containsEntry("version.major", "1")
                .containsEntry("project.version.major", "1")
                .containsEntry("version.minor", "2")
                .containsEntry("project.version.minor", "2")
                .containsEntry("version.dotminor", ".2")
                .containsEntry("project.version.dotminor", ".2")
                .containsEntry("version.patch", "3")
                .containsEntry("project.version.patch", "3")
                .containsEntry("version.dotpatch", ".3")
                .containsEntry("project.version.dotpatch", ".3")
                .containsEntry("version.prerelease", "SNAPSHOT")
                .containsEntry("project.version.prerelease", "SNAPSHOT")
                .containsEntry("version.minusprerelease", "-SNAPSHOT")
                .containsEntry("project.version.minusprerelease", "-SNAPSHOT")
                .containsEntry("version.build", "alpha.123")
                .containsEntry("project.version.build", "alpha.123")
                .containsEntry("version.plusbuild", "+alpha.123")
                .containsEntry("project.version.plusbuild", "+alpha.123");
    }

    @Test
    void shouldCreateVersionPlaceholdersForReleaseVersion() {
        Version version = Version.of(2, 0, 0);
        Map<String, Object> placeholders = GitverVersionedModuleInfo.getVersionPlaceholders(version);
        assertThat(placeholders)
                .containsEntry("version", "2.0.0")
                .containsEntry("version.prerelease", "")
                .containsEntry("version.minusprerelease", "")
                .containsEntry("version.build", "")
                .containsEntry("version.plusbuild", "");
    }

    @ParameterizedTest
    @CsvSource({
            "'${artifactId}-${version}', 'my-app-1.2.3'",
            "'v${version}', 'v1.2.3'",
            "'${version.major}.${version.minor}.${version.patch}', '1.2.3'",
            "'release-${version.major}', 'release-1'",
            "'${version.dotminor}${version.dotpatch}', '.2.3'",
    })
    void shouldConvertFormatToPattern(String format, String expectedMatch) {
        Map<String, String> extraPlaceholders = Map.of("artifactId", "my-app");
        Pattern pattern = GitverVersionedModuleInfo.convertFormatToPattern(format, extraPlaceholders);
        assertThat(pattern.matcher(expectedMatch).matches()).isTrue();
    }

    @Test
    void shouldThrowExceptionForUnknownPlaceholder() {
        String format = "${unknown.placeholder}";
        Map<String, String> extraPlaceholders = Map.of();
        assertThatThrownBy(() -> GitverVersionedModuleInfo.convertFormatToPattern(format, extraPlaceholders))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown tag format placeholder: unknown.placeholder");
    }

    @Test
    void shouldThrowExceptionForFormatWithoutVersionInfo() {
        String format = "just-text";
        Map<String, String> extraPlaceholders = Map.of();
        assertThatThrownBy(() -> GitverVersionedModuleInfo.convertFormatToPattern(format, extraPlaceholders))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("No version info in format");
    }

    @ParameterizedTest
    @CsvSource({
            "'v${version}', 'v1.2.3', '1.2.3'",
            "'${artifactId}-${version}', 'my-app-2.1.0-SNAPSHOT', '2.1.0-SNAPSHOT'",
            "'release-${version.major}.${version.minor}.${version.patch}', 'release-1.0.5', '1.0.5'",
            "'v${version.major}${version.dotminor}${version.dotpatch}', 'v1', '1.0.0'",
            "'${version.dotminor}${version.dotpatch}', '', '0.0.0'",
    })
    void shouldParseVersionFromString(String format, String input, String expectedVersion) {
        Map<String, String> extraPlaceholders = Map.of("artifactId", "my-app");
        Pattern pattern = GitverVersionedModuleInfo.convertFormatToPattern(format, extraPlaceholders);
        Version version = GitverVersionedModuleInfo.tryParseVersion(pattern, input);
        assertThat(version).isNotNull();
        assertThat(version.toString()).isEqualTo(expectedVersion);
    }

    @Test
    void shouldReturnNullForNonMatchingString() {
        String format = "v${version}";
        Map<String, String> extraPlaceholders = Map.of();
        Pattern pattern = GitverVersionedModuleInfo.convertFormatToPattern(format, extraPlaceholders);
        Version version = GitverVersionedModuleInfo.tryParseVersion(pattern, "not-matching");
        assertThat(version).isNull();
    }

    @Test
    void shouldParseVersionWithBuildMetadata() {
        String format = "v${version}";
        Map<String, String> extraPlaceholders = Map.of();
        Pattern pattern = GitverVersionedModuleInfo.convertFormatToPattern(format, extraPlaceholders);
        Version version = GitverVersionedModuleInfo.tryParseVersion(pattern, "v1.2.3-beta+build.123");
        assertThat(version).isNotNull();
        assertThat(version.majorVersion()).isEqualTo(1);
        assertThat(version.minorVersion()).isEqualTo(2);
        assertThat(version.patchVersion()).isEqualTo(3);
        assertThat(version.preReleaseVersion()).hasValue("beta");
        assertThat(version.buildMetadata()).hasValue("build.123");
    }

    @Test
    void shouldDetectChangedModule() {
        GitverVersionedModuleInfo info = new GitverVersionedModuleInfo()
                .setCurrentVersion(Version.of(1, 2, 3))
                .setLastReleasedVersion(Version.of(1, 2, 2));
        assertThat(info.isChanged()).isTrue();
    }

    @Test
    void shouldDetectUnchangedModule() {
        Version version = Version.of(1, 2, 3);
        GitverVersionedModuleInfo info = new GitverVersionedModuleInfo()
                .setCurrentVersion(version)
                .setLastReleasedVersion(version);
        assertThat(info.isChanged()).isFalse();
    }

    @Test
    void shouldGetCurrentVersionString() {
        Version version = Version.of(1, 2, 3, "SNAPSHOT");
        GitverVersionedModuleInfo info = new GitverVersionedModuleInfo()
                .setCurrentVersion(version);
        String versionString = info.getCurrentVersionString("v${version.major}.${version.minor}${version.dotpatch}${version.minusprerelease}");
        assertThat(versionString).isEqualTo("v1.2.3-SNAPSHOT");
    }

    @Test
    void shouldHandleComplexVersionFormat() {
        String format = "${artifactId}-v${version.major}.${version.minor}.${version.patch}${version.minusprerelease}${version.plusbuild}";
        Map<String, String> extraPlaceholders = Map.of("artifactId", "test-app");
        Pattern pattern = GitverVersionedModuleInfo.convertFormatToPattern(format, extraPlaceholders);
        Version version = GitverVersionedModuleInfo.tryParseVersion(pattern, "test-app-v2.1.0-rc1+build.456");
        assertThat(version).isNotNull();
        assertThat(version.toString()).isEqualTo("2.1.0-rc1+build.456");
    }

    @Test
    void shouldKeepDeclaredVersionVerbatim() {
        assertThat(GitverVersionedModuleInfo.getVersionPlaceholders("5.6"))
                .containsEntry("version", "5.6")
                .containsEntry("version.major", "5")
                .containsEntry("version.dotminor", ".6")
                .containsEntry("version.patch", "0");
        assertThat(GitverVersionedModuleInfo.getVersionPlaceholders("5.6.7.Final"))
                .containsEntry("version", "5.6.7.Final")
                .doesNotContainKey("version.major");
        assertThat(GitverVersionedModuleInfo.getVersionPlaceholders("1.0.0-01"))
                .containsEntry("version", "1.0.0-01")
                .doesNotContainKey("version.major");
    }
}
