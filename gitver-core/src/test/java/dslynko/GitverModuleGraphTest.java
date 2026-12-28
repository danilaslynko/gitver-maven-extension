package dslynko;

import dslynko.config.Config;
import dslynko.config.IncrementStrategy;
import dslynko.config.SessionConfig;
import dslynko.utils.Git;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GitverModuleGraphTest {
    private final GitverModule library = new GitverModule("example", "lib", "lib", List.of(), List.of());
    private final GitverModule app = new GitverModule("example", "app", "app", List.of(), List.of(library.id()));
    private final Map<String, GitverModule> modules = Map.of(app.id(), app, library.id(), library);
    private final Config config = new Config().setStrategy(IncrementStrategy.PATCH)
            .setTagFormat("${artifactId}-${version}").setExcludePaths(List.of());
    private final SessionConfig session = new SessionConfig().setRelease(true);
    private Git git;

    @BeforeEach
    void changeLibraryAfterRelease(@TempDir Path repo) throws IOException {
        git = Git.init(repo.toFile());
        for (var module : modules.values()) {
            var dir = Files.createDirectory(repo.resolve(module.gitRootRelativePath()));
            Files.writeString(dir.resolve("source.txt"), "initial");
        }
        git.executeAndGetOutput("add", ".");
        git.executeAndGetOutput("commit", "-m", "Initial version");
        git.executeAndGetOutput("tag", "-a", "lib-1.0.0", "-m", "Library release");
        git.executeAndGetOutput("tag", "-a", "app-2.0.0", "-m", "Application release");
        Files.writeString(repo.resolve("lib/source.txt"), "updated");
        git.executeAndGetOutput("commit", "-am", "Change library");
    }

    @Test
    void separateVersionsFollowDependencies() {
        var versions = new GitverSeparateModuleVersionProcessor(git, config, session, modules).processModules();
        assertThat(versions.get(library.id()).getCurrentVersion()).hasToString("1.0.1");
        assertThat(versions.get(app.id()).getCurrentVersion()).hasToString("2.0.1");
    }

    @Test
    void changeBelongsToModuleWithExactDirectory(@TempDir Path repo) throws IOException {
        var git = Git.init(repo.toFile());
        var modules = new HashMap<String, GitverModule>();
        for (var directory : List.of("lib", "lib-extra", "модуль")) {
            var module = new GitverModule("example", directory, directory, List.of(), List.of());
            modules.put(module.id(), module);
            Files.writeString(Files.createDirectory(repo.resolve(directory)).resolve("source.txt"), "initial");
        }
        git.executeAndGetOutput("add", ".");
        git.executeAndGetOutput("commit", "-m", "Initial version");
        for (var directory : List.of("lib", "lib-extra", "модуль")) {
            git.executeAndGetOutput("tag", "-a", directory + "-1.0.0", "-m", "Release");
        }
        Files.writeString(repo.resolve("lib-extra/source.txt"), "updated");
        Files.writeString(repo.resolve("модуль/source.txt"), "updated");

        // Одинаково для незакоммиченных и закоммиченных изменений
        for (var commit : new boolean[]{false, true}) {
            if (commit) {
                git.executeAndGetOutput("commit", "-am", "Change modules");
            }
            var versions = new GitverSeparateModuleVersionProcessor(git, config, session, modules).processModules();
            assertThat(versions.get("example:lib").getCurrentVersion()).hasToString("1.0.0");
            assertThat(versions.get("example:lib-extra").getCurrentVersion()).hasToString("1.0.1");
            assertThat(versions.get("example:модуль").getCurrentVersion()).hasToString("1.0.1");
        }
    }

    @Test
    void unifiedVersionsFollowSelectedRoot() {
        var versions = new GitverUniModuleVersionProcessor(git, config, session, modules, app).processModules();
        assertThat(versions.get(library.id()).getCurrentVersion()).hasToString("2.0.1");
        assertThat(versions.get(app.id()).getCurrentVersion()).hasToString("2.0.1");
    }
}
