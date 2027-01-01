package dslynko.utils;

import dslynko.config.SessionConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConfigUtilsTest {

    @Test
    void shouldMergeExcludePathsOfMatchingBranches(@TempDir Path root) throws IOException {
        Files.writeString(Files.createDirectory(root.resolve(".mvn")).resolve("gitver.xml"), """
                <config>
                    <branch pattern="main">
                        <strategy>MINOR</strategy>
                        <excludePaths>docs, samples\\demo</excludePaths>
                    </branch>
                    <branch pattern="release/.*">
                        <excludePaths>other</excludePaths>
                    </branch>
                    <excludePaths>common, docs</excludePaths>
                </config>
                """);

        var config = ConfigUtils.readXmlConfig(new SessionConfig().setBranch("main"), root.toFile());

        assertThat(config.getExcludePaths()).containsExactly("docs", "samples/demo", "common");
    }

    @Test
    void shouldTakeReleaseLifecycleGoalFromMatchingBranch(@TempDir Path root) throws IOException {
        var pom = releaseProject(root, "release/1.x");

        assertThat(ConfigUtils.readReleaseLifecycleGoal(new Properties(), new Properties(), pom)).isEqualTo("deploy");
    }

    @Test
    void shouldFallBackToCommonReleaseLifecycleGoal(@TempDir Path root) throws IOException {
        var pom = releaseProject(root, "feature/x");

        assertThat(ConfigUtils.readReleaseLifecycleGoal(new Properties(), new Properties(), pom)).isEqualTo("install");
    }

    @Test
    void shouldPreferReleaseLifecycleGoalProperty(@TempDir Path root) throws IOException {
        var pom = releaseProject(root, "release/1.x");
        var userProperties = new Properties();
        userProperties.setProperty(ConfigUtils.GITVER_RELEASE_LIFECYCLE_GOAL_PROPERTY, " package ");

        assertThat(ConfigUtils.readReleaseLifecycleGoal(userProperties, new Properties(), pom)).isEqualTo("package");
    }

    @Test
    void shouldRejectSeveralReleaseLifecycleGoals() {
        var userProperties = new Properties();
        userProperties.setProperty(ConfigUtils.GITVER_RELEASE_LIFECYCLE_GOAL_PROPERTY, "install deploy");

        assertThatThrownBy(() -> ConfigUtils.readReleaseLifecycleGoal(userProperties, new Properties(), null))
                .hasMessageContaining(ConfigUtils.GITVER_RELEASE_LIFECYCLE_GOAL_PROPERTY);
    }

    /**
     * Без {@code gitver.xml} ветка не нужна, и git не вызывается.
     */
    @Test
    void shouldReleaseWithVerifyByDefault(@TempDir Path root) throws IOException {
        Files.createDirectory(root.resolve(".mvn"));
        var pom = Files.writeString(root.resolve("pom.xml"), "<project/>").toFile();

        assertThat(ConfigUtils.readReleaseLifecycleGoal(new Properties(), new Properties(), pom)).isEqualTo("verify");
        assertThat(ConfigUtils.readReleaseLifecycleGoal(new Properties(), new Properties(), null)).isEqualTo("verify");
    }

    private static File releaseProject(Path root, String branch) throws IOException {
        var git = Git.init(root.toFile());
        git.execute("symbolic-ref", "HEAD", "refs/heads/" + branch);
        Files.writeString(Files.createDirectory(root.resolve(".mvn")).resolve("gitver.xml"), """
                <config>
                    <branch pattern=".*">
                        <strategy>PATCH</strategy>
                    </branch>
                    <branch pattern="release/.*">
                        <releaseLifecycleGoal>deploy</releaseLifecycleGoal>
                    </branch>
                    <releaseLifecycleGoal>install</releaseLifecycleGoal>
                </config>
                """);
        return Files.writeString(root.resolve("pom.xml"), "<project/>").toFile();
    }
}
