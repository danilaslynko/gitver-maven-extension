package dslynko;

import dslynko.config.Config;
import dslynko.config.IncrementStrategy;
import dslynko.config.SessionConfig;
import dslynko.utils.Git;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Git хранит дату тега с точностью до секунды, поэтому у двух быстрых релизов подряд она совпадает.
 */
class LastReleasedTagTest {
    private static final String SAME_SECOND = "2026-01-01T00:00:00Z";
    private static final String LATER = "2026-01-02T00:00:00Z";

    @TempDir
    Path directory;

    private final GitverModule module = new GitverModule("dslynko.test", "app", "", List.of(), List.of());
    private final Map<String, GitverModule> modules = Map.of(module.id(), module);
    private final Config config = new Config()
            .setStrategy(IncrementStrategy.MINOR)
            .setTagFormat("${artifactId}-${version}")
            .setVersionFormat("${version}");

    private Git git;

    @BeforeEach
    void setUp() {
        git = Git.init(directory.toFile());
    }

    @ParameterizedTest
    @CsvSource({"0.1.0, 0.2.0, 0.3.0", "1.9.0, 1.10.0, 1.11.0"})
    void shouldContinueFromHighestVersionWhenTagsAreCreatedInTheSameSecond(String first, String second, String expected) {
        commit("first");
        tag("app-" + first, SAME_SECOND);
        commit("second");
        tag("app-" + second, SAME_SECOND);
        commit("third");

        assertCalculatedVersion(expected);
    }

    @Test
    void shouldPreferLatestTagOverHighestVersion() {
        commit("first");
        tag("app-5.0.0", SAME_SECOND);
        commit("second");
        tag("app-1.0.0", LATER);
        commit("third");

        assertCalculatedVersion("1.1.0");
    }

    @Test
    void shouldRecognizeLightweightTag() {
        commit("first");
        assertThat(git.execute("tag", "app-1.0.0")).isZero();

        assertCalculatedVersion("1.0.0");

        commit("second");

        assertCalculatedVersion("1.1.0");
    }

    private void assertCalculatedVersion(String expected) {
        var session = new SessionConfig();
        var separate = new GitverSeparateModuleVersionProcessor(git, config, session, modules).processModules();
        var uni = new GitverUniModuleVersionProcessor(git, config, session, modules, module).processModules();

        assertThat(separate.get(module.id()).getCurrentVersion()).hasToString(expected);
        assertThat(uni.get(module.id()).getCurrentVersion()).hasToString(expected);
    }

    private void commit(String content) {
        try {
            Files.writeString(directory.resolve("file.txt"), content);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        assertThat(git.execute("add", ".")).isZero();
        assertThat(git.execute("commit", "-m", content)).isZero();
    }

    private void tag(String name, String date) {
        var builder = new ProcessBuilder("git", "tag", "-a", name, "-m", name)
                .directory(directory.toFile())
                .redirectErrorStream(true)
                .redirectOutput(new File(directory.toFile(), ".git/tag.log"));
        builder.environment().put("GIT_COMMITTER_DATE", date);
        try {
            assertThat(builder.start().waitFor()).isZero();
        } catch (IOException | InterruptedException e) {
            throw new RuntimeException(e);
        }
    }
}
