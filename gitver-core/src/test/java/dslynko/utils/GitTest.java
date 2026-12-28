package dslynko.utils;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.*;

class GitTest {

    @TempDir
    Path tempDir;

    private File gitRepoDir;
    private Git git;

    @BeforeEach
    void setUp() throws IOException {
        gitRepoDir = tempDir.toFile();

        git = Git.init(gitRepoDir);

        createFile("README.md", "# Test Project");
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");
    }

    @Test
    void shouldFindGitRoot() {
        File subDir = new File(gitRepoDir, "subdir");
        subDir.mkdirs();

        Git git = new Git(subDir);
        assertThat(git.getRoot()).isEqualTo(gitRepoDir);
    }

    @Test
    void shouldThrowExceptionWhenGitRepositoryNotFound() {
        File nonGitDir = new File(tempDir.getParent().toFile(), "non-git");
        nonGitDir.mkdirs();
        assertThatThrownBy(() -> new Git(nonGitDir))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Could not find git repository");
    }

    @Test
    void shouldExecuteGitCommandSuccessfully() {
        int exitCode = git.execute("status", "--porcelain");
        assertThat(exitCode).isEqualTo(0);
    }

    @Test
    void shouldExecuteAndGetOutput() throws IOException {
        createFile("test.txt", "test content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Add test file");
        String output = git.executeAndGetOutput("log", "--oneline", "-1");
        assertThat(output).contains("Add test file");
    }

    @Test
    void shouldConsumeLines() throws IOException {
        createFile("file1.txt", "content1");
        createFile("file2.txt", "content2");
        git.execute("add", ".");
        git.execute("commit", "-m", "Add files");

        StringBuilder result = new StringBuilder();

        git.consumeLines(line -> {
            if (result.length() > 0) {
                result.append("\n");
            }
            result.append(line);
        }, "ls-files");

        String output = result.toString();
        assertThat(output).contains("file1.txt");
        assertThat(output).contains("file2.txt");
        assertThat(output).contains("README.md");
    }

    @Test
    void shouldReturnsNonZeroCodeOnFailedCommand() {
        assertThat(git.execute("invalid-command")).isEqualTo(1);
    }

    @Test
    void shouldGetEmptyOutputForNoResults() {
        String output = git.executeAndGetOutput("log", "--oneline", "--since=2030-01-01");
        assertThat(output).isEmpty();
    }

    @Test
    void shouldInitializeNewRepository() throws IOException {
        File newRepoDir = new File(tempDir.toFile(), "new-repo");
        newRepoDir.mkdirs();
        Git newGit = Git.init(newRepoDir);
        assertThat(newGit.getRoot()).isEqualTo(newRepoDir);
        assertThat(new File(newRepoDir, ".git")).exists();
    }


    @Test
    void shouldFindWorktreeRoot() {
        var worktreeDir = new File(gitRepoDir, "worktree");
        assertThat(git.execute("worktree", "add", worktreeDir.getAbsolutePath(), "-b", "feature")).isZero();
        assertThat(new File(worktreeDir, ".git")).isFile();

        assertThat(new Git(worktreeDir).getRoot()).isEqualTo(worktreeDir);
        assertThat(new Git(new File(worktreeDir, "README.md")).getRoot()).isEqualTo(worktreeDir);

        var worktreeSubDir = new File(worktreeDir, "module/src");
        worktreeSubDir.mkdirs();
        assertThat(new Git(worktreeSubDir).getRoot()).isEqualTo(worktreeDir);
    }

    @Test
    void shouldExecuteGitCommandsInWorktree() {
        git.execute("tag", "-a", "v1.0.0", "-m", "Release 1.0.0");

        var worktreeDir = new File(gitRepoDir, "worktree");
        assertThat(git.execute("worktree", "add", worktreeDir.getAbsolutePath(), "-b", "feature")).isZero();

        var worktreeGit = new Git(worktreeDir);
        assertThat(worktreeGit.executeAndGetOutput("tag", "--list")).contains("v1.0.0");
        assertThat(worktreeGit.executeAndGetOutput("symbolic-ref", "--short", "HEAD")).isEqualTo("feature");
    }

    @Test
    void shouldIgnoreGitFileWithoutGitDirLink() throws IOException {
        var subDir = new File(gitRepoDir, "not-a-worktree");
        subDir.mkdirs();
        Files.writeString(new File(subDir, ".git").toPath(), "some garbage");

        assertThat(new Git(subDir).getRoot()).isEqualTo(gitRepoDir);
    }


    @Test
    void shouldListChangedFilesWithSpecialNames() throws IOException {
        for (var name : new String[]{"модуль.txt", "with space.txt", "quote\".txt", "back\\slash.txt", "old.txt"}) {
            createFile(name, name);
        }
        git.execute("add", ".");
        git.execute("commit", "-m", "Add files");
        for (var name : new String[]{"модуль.txt", "with space.txt", "quote\".txt", "back\\slash.txt"}) {
            createFile(name, "changed");
        }
        git.execute("mv", "old.txt", "новый.txt");

        assertThat(git.changedFiles()).containsExactlyInAnyOrder(
                "модуль.txt", "with space.txt", "quote\".txt", "back\\slash.txt", "old.txt", "новый.txt");
    }

    @Test
    void shouldCompareWholePathSegments() {
        assertThat(Git.isInside("lib/a.txt", "lib")).isTrue();
        assertThat(Git.isInside("lib/a.txt", "lib/")).isTrue();
        assertThat(Git.isInside("lib", "lib")).isTrue();
        assertThat(Git.isInside("lib/a.txt", "")).isTrue();
        assertThat(Git.isInside("lib-extra/a.txt", "lib")).isFalse();
        assertThat(Git.isInside("lib.txt", "lib")).isFalse();
    }

    private void createFile(String fileName, String content) throws IOException {
        File file = new File(gitRepoDir, fileName);
        Files.write(file.toPath(), content.getBytes());
    }
}
