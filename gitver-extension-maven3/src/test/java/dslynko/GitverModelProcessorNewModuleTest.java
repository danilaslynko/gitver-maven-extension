package dslynko;

import org.apache.maven.model.Model;
import org.apache.maven.model.building.DefaultModelProcessor;
import org.apache.maven.model.building.FileModelSource;
import org.apache.maven.model.building.ModelProcessor;
import org.apache.maven.model.io.DefaultModelReader;
import org.apache.maven.model.locator.DefaultModelLocator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import dslynko.utils.Git;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Под m2e процессор живёт, пока жив IDE, и видит модули, добавленные после первого чтения (например после
 * переключения ветки).
 */
class GitverModelProcessorNewModuleTest {

    private static final String ROOT_POM = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <groupId>dslynko.test</groupId>
                <artifactId>root</artifactId>
                <version>1.0-SNAPSHOT</version>
                <packaging>pom</packaging>
                <modules>%s</modules>
            </project>
            """;

    private static final String MODULE_POM = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <parent>
                    <groupId>dslynko.test</groupId>
                    <artifactId>root</artifactId>
                    <version>1.0-SNAPSHOT</version>
                </parent>
                <artifactId>%s</artifactId>
            </project>
            """;

    private static final String STANDALONE_POM = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <groupId>dslynko.test</groupId>
                <artifactId>standalone</artifactId>
                <version>1.0-SNAPSHOT</version>
            </project>
            """;

    @TempDir
    Path tempDir;

    private Git git;
    private GitverModelProcessor processor;

    @BeforeEach
    void setUp() throws IOException {
        git = Git.init(tempDir.toFile());
        Files.createDirectory(tempDir.resolve(".mvn"));
        Files.writeString(tempDir.resolve(".mvn/gitver.xml"), """
                <config>
                    <tagFormat>v${version.major}</tagFormat>
                    <versionFormat>${version.major}${version.minusprerelease}</versionFormat>
                    <uniVersion/>
                    <branch pattern="master|main">
                        <strategy>MAJOR</strategy>
                    </branch>
                </config>
                """);
        Files.writeString(tempDir.resolve(".gitignore"), GitverVersioning.GITVER_POM_FILENAME);
        Files.writeString(tempDir.resolve("pom.xml"), ROOT_POM.formatted("<module>core</module>"));
        writeModule("core");
        commit("Initial commit");

        processor = newProcessor();
    }

    private static GitverModelProcessor newProcessor() {
        var result = new GitverModelProcessor(new GitverVersioning());
        result.setDelegatedModelProcessor(List.of(new DefaultModelProcessor()
                .setModelLocator(new DefaultModelLocator())
                .setModelReader(new DefaultModelReader())));
        return result;
    }

    @Test
    void shouldManageModuleAddedAfterFirstRead() throws IOException {
        var rootVersion = read("pom.xml").getVersion();
        assertThat(rootVersion).isNotEqualTo("1.0-SNAPSHOT");
        assertThat(read("core/pom.xml").getParent().getVersion()).isEqualTo(rootVersion);

        Files.writeString(tempDir.resolve("pom.xml"), ROOT_POM.formatted("<module>core</module><module>extra</module>"));
        writeModule("extra");
        commit("Add module");

        var extra = read("extra/pom.xml");

        assertThat(extra.getParent().getVersion()).isEqualTo(rootVersion);
        assertThat(extra.getVersion()).isEqualTo(rootVersion);
        assertThat(tempDir.resolve("extra").resolve(GitverVersioning.GITVER_POM_FILENAME)).exists();
        assertThat(read("core/pom.xml").getProperties()).containsKey("gitver.extra.version");
    }

    @Test
    void shouldLeaveUnrelatedPomUntouched() throws IOException {
        var rootVersion = read("pom.xml").getVersion();
        Files.createDirectories(tempDir.resolve("src/it/standalone"));
        Files.writeString(tempDir.resolve("src/it/standalone/pom.xml"), STANDALONE_POM);

        var standalone = read("src/it/standalone/pom.xml");

        assertThat(standalone.getVersion()).isEqualTo("1.0-SNAPSHOT");
        assertThat(tempDir.resolve("src/it/standalone").resolve(GitverVersioning.GITVER_POM_FILENAME)).doesNotExist();
        assertThat(read("core/pom.xml").getParent().getVersion()).isEqualTo(rootVersion);
    }

    @Test
    void shouldIgnoreModuleOfProjectCopyInside() throws IOException {
        var rootVersion = read("pom.xml").getVersion();
        // Копия проекта внутри него, как git worktree: те же GAV, но свой корень
        Files.createDirectories(tempDir.resolve("worktree/.mvn"));
        Files.writeString(tempDir.resolve("worktree/pom.xml"), ROOT_POM.formatted("<module>core</module><module>copy-only</module>"));
        writeModule("worktree/core", "core");
        writeModule("worktree/copy-only", "copy-only");

        var copyOnly = read("worktree/copy-only/pom.xml");

        assertThat(copyOnly.getParent().getVersion()).isEqualTo("1.0-SNAPSHOT");
        assertThat(tempDir.resolve("worktree/copy-only").resolve(GitverVersioning.GITVER_POM_FILENAME)).doesNotExist();
        assertThat(read("core/pom.xml").getProperties()).doesNotContainKey("gitver.copy-only.version");
        assertThat(read("core/pom.xml").getParent().getVersion()).isEqualTo(rootVersion);
    }

    @Test
    void shouldRecalculateVersionsAfterNewTag() throws IOException {
        var before = read("core/pom.xml").getParent().getVersion();

        // как rebase на master с новым тегом: pom не меняются, меняется только git
        git.execute("tag", "v5");
        Files.writeString(tempDir.resolve("README.md"), "after tag");
        commit("After tag");

        var expected = newProcessor().read(pom("core/pom.xml"), source("core/pom.xml")).getParent().getVersion();
        assertThat(expected).isNotEqualTo(before);
        assertThat(read("core/pom.xml").getParent().getVersion()).isEqualTo(expected);
        assertThat(read("pom.xml").getVersion()).isEqualTo(expected);
    }

    private void writeModule(String artifactId) throws IOException {
        writeModule(artifactId, artifactId);
    }

    private void writeModule(String path, String artifactId) throws IOException {
        Files.createDirectories(tempDir.resolve(path));
        Files.writeString(tempDir.resolve(path).resolve("pom.xml"), MODULE_POM.formatted(artifactId));
    }

    private void commit(String message) {
        git.execute("add", ".");
        git.execute("commit", "-m", message);
    }

    private Model read(String path) throws IOException {
        return processor.read(pom(path), source(path));
    }

    private File pom(String path) {
        return tempDir.resolve(path).toFile();
    }

    private Map<String, ?> source(String path) {
        return Map.of(ModelProcessor.SOURCE, new FileModelSource(pom(path)));
    }
}
