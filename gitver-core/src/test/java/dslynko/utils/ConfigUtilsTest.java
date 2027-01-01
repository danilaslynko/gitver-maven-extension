package dslynko.utils;

import dslynko.config.SessionConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
    void shouldPreferCheckedOutBranchOverCiVariables(@TempDir Path root) throws IOException {
        var git = repository(root);
        git.execute("checkout", "-b", "local-branch");

        var session = ConfigUtils.readSessionConfig(new Properties(), gitHubPush("ci-branch"), git);

        assertThat(session.getBranch()).isEqualTo("local-branch");
    }

    @Test
    void shouldTakeBranchFromCiOnDetachedHead(@TempDir Path root) throws IOException {
        var git = detachedRepository(root);

        var session = ConfigUtils.readSessionConfig(new Properties(), gitHubPush("ci-branch"), git);

        assertThat(session.getBranch()).isEqualTo("ci-branch");
    }

    @Test
    void shouldPreferExplicitPropertyOverCi(@TempDir Path root) throws IOException {
        var git = detachedRepository(root);
        var userProperties = new Properties();
        userProperties.setProperty(ConfigUtils.GITVER_BRANCH_PROPERTY, "explicit");

        var session = ConfigUtils.readSessionConfig(userProperties, gitHubPush("ci-branch"), git);

        assertThat(session.getBranch()).isEqualTo("explicit");
    }

    @Test
    void shouldPreferBranchEnvironmentVariableOverCi(@TempDir Path root) throws IOException {
        var git = detachedRepository(root);
        var systemProperties = gitHubPush("ci-branch");
        systemProperties.setProperty("env.GITVER_EXTENSION_BRANCH", "from-env");

        var session = ConfigUtils.readSessionConfig(new Properties(), systemProperties, git);

        assertThat(session.getBranch()).isEqualTo("from-env");
    }

    @Test
    void shouldIgnoreCiWhenDetectionDisabled(@TempDir Path root) throws IOException {
        var git = detachedRepository(root);
        var userProperties = new Properties();
        userProperties.setProperty(ConfigUtils.GITVER_CI_BRANCH_DETECTION_PROPERTY, "false");

        assertThatThrownBy(() -> ConfigUtils.readSessionConfig(userProperties, gitHubPush("ci-branch"), git))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Could not determine current Git branch");
    }

    @Test
    void shouldIgnoreCiWhenDetectionDisabledByEnvironment(@TempDir Path root) throws IOException {
        var git = detachedRepository(root);
        var systemProperties = gitHubPush("ci-branch");
        systemProperties.setProperty("env.GITVER_EXTENSION_CIBRANCHDETECTION", "false");

        assertThatThrownBy(() -> ConfigUtils.readSessionConfig(new Properties(), systemProperties, git))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Could not determine current Git branch");
    }

    @Test
    void shouldFailOnCiTagBuild(@TempDir Path root) throws IOException {
        var git = detachedRepository(root);
        var systemProperties = new Properties();
        systemProperties.setProperty("env.GITLAB_CI", "true");
        systemProperties.setProperty("env.CI_COMMIT_TAG", "v1.2.3");

        assertThatThrownBy(() -> ConfigUtils.readSessionConfig(new Properties(), systemProperties, git))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("GitLab CI builds tag v1.2.3")
                .hasMessageContaining("-Dgitver-extension.branch");
    }

    @Test
    void shouldStripRemoteFromJenkinsGitBranch(@TempDir Path root) throws IOException {
        var git = detachedRepository(root);
        git.execute("remote", "add", "company", root.toUri().toString());
        var systemProperties = new Properties();
        systemProperties.setProperty("env.JENKINS_URL", "https://ci/");
        systemProperties.setProperty("env.GIT_BRANCH", "company/feature/x");

        var session = ConfigUtils.readSessionConfig(new Properties(), systemProperties, git);

        assertThat(session.getBranch()).isEqualTo("feature/x");
    }

    private static Properties gitHubPush(String branch) {
        var properties = new Properties();
        properties.setProperty("env.GITHUB_ACTIONS", "true");
        properties.setProperty("env.GITHUB_REF", "refs/heads/" + branch);
        return properties;
    }

    private static Git repository(Path root) throws IOException {
        var git = Git.init(root.toFile());
        Files.writeString(root.resolve("README.md"), "test");
        git.execute("add", ".");
        git.execute("commit", "-m", "init");
        return git;
    }

    private static Git detachedRepository(Path root) throws IOException {
        var git = repository(root);
        git.execute("checkout", "--detach");
        return git;
    }
}
