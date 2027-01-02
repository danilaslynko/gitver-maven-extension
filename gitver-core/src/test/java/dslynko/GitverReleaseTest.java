package dslynko;

import dslynko.utils.Git;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * В shallow clone не видно тегов за границей истории, и версии начинаются с нуля. Релиз из такого клона выпустил бы
 * 0.1.0 и запушил бы теги, которые как самые новые сбили бы версии и в полных клонах.
 */
class GitverReleaseTest {

    @TempDir
    Path directory;

    private File origin;
    private File clone;

    @BeforeEach
    void setUp() throws IOException {
        origin = directory.resolve("origin").toFile();
        var git = Git.init(origin);
        commit(git, "a.txt");
        git.execute("tag", "-a", "app-1.0.0", "-m", "release");
        commit(git, "b.txt");

        clone = directory.resolve("clone").toFile();
        assertThat(git.execute("clone", "--depth", "1", "file://" + origin.getAbsolutePath(), clone.getAbsolutePath())).isZero();
    }

    @Test
    void shouldForbidReleaseFromShallowClone() {
        assertThat(new Git(clone).isShallow()).isTrue();
        assertThat(GitverRelease.check(clone, false)).hasValue(GitverRelease.SHALLOW_REPOSITORY);
    }

    @Test
    void shouldNotTagInShallowClone() {
        var git = new Git(clone);
        var head = git.executeAndGetOutput("rev-parse", "HEAD");

        assertThatThrownBy(() -> GitverRelease.tag(clone, "app", "app-0.1.0", "release", head))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(GitverRelease.SHALLOW_REPOSITORY + ", unable to tag app");
        assertThat(git.executeAndGetOutput("tag", "--list")).isEmpty();
    }

    @Test
    void shouldAllowReleaseAfterUnshallow() {
        var git = new Git(clone);
        assertThat(git.execute("fetch", "--unshallow", "--tags")).isZero();

        assertThat(git.isShallow()).isFalse();
        assertThat(git.executeAndGetOutput("tag", "--list")).isEqualTo("app-1.0.0");
        assertThat(GitverRelease.check(clone, false)).isEmpty();
    }

    @Test
    void shouldNotTreatFullRepositoryAsShallow() {
        assertThat(new Git(origin).isShallow()).isFalse();
    }

    private static void commit(Git git, String file) throws IOException {
        Files.writeString(new File(git.getRoot(), file).toPath(), file);
        git.execute("add", file);
        git.execute("commit", "-m", file);
    }
}
