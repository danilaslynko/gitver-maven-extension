package dslynko;

import dslynko.utils.Git;
import org.apache.maven.model.building.DefaultModelProcessor;
import org.apache.maven.model.building.FileModelSource;
import org.apache.maven.model.building.ModelProcessor;
import org.apache.maven.model.io.DefaultModelReader;
import org.apache.maven.model.locator.DefaultModelLocator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GitverVersioningTest {

    @TempDir
    Path root;

    private Git git;

    @BeforeEach
    void setUp() throws IOException {
        git = Git.init(root.toFile());
        Files.writeString(root.resolve(".gitignore"), ".gitver-pom.xml");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldCalculateVersionFromGitTags(boolean uniVersion) throws IOException {
        writeConfig("<snapshotSuffix/>" + (uniVersion ? "<uniVersion/>" : ""));
        writePom("", "<artifactId>root</artifactId><groupId>example</groupId><version>1</version>");
        commit("Initial commit");
        git.execute("tag", "-a", "root-1.0.0", "-m", "Release");
        assertThat(calculate("")).isEqualTo("1.0.0");

        Files.writeString(root.resolve("new-file.txt"), "new content");
        git.execute("add", ".");
        assertThat(calculate("")).isEqualTo("1.1.0");

        commit("Add new feature");
        assertThat(calculate("")).isEqualTo("1.1.0");
    }

    @Test
    void shouldGenerateBuildMetadata() throws IOException {
        writeConfig("""
                <snapshotSuffix>SNAPSHOT</snapshotSuffix>
                <buildMetaFormat>alpha.${git.commit.timestamp}.${git.commit.hash.short}</buildMetaFormat>
                """);
        writePom("", "<artifactId>root</artifactId><groupId>example</groupId><version>1</version>");
        commit("Initial commit");
        git.execute("tag", "-a", "root-1.0.0", "-m", "Release");

        Files.writeString(root.resolve("new-file.txt"), "new content");
        git.execute("add", ".");
        assertThat(calculate("")).isEqualTo("1.1.0-SNAPSHOT+alpha.0.null");

        commit("Add new feature");
        var commit = git.executeAndGetOutput("log", "-1", "--pretty=%at000.%H");
        assertThat(calculate("")).isEqualTo("1.1.0-SNAPSHOT+alpha." + commit.substring(0, commit.indexOf('.') + 8));
    }

    private String calculate(String module) throws IOException {
        var processor = new GitverModelProcessor(new GitverVersioning());
        processor.setDelegatedModelProcessor(List.of(new DefaultModelProcessor()
                .setModelLocator(new DefaultModelLocator())
                .setModelReader(new DefaultModelReader())));
        var pom = root.resolve(module).resolve("pom.xml").toFile();
        return processor.read(pom, Map.of(ModelProcessor.SOURCE, new FileModelSource(pom))).getVersion();
    }

    private void writeConfig(String settings) throws IOException {
        Files.createDirectories(root.resolve(".mvn"));
        Files.writeString(root.resolve(".mvn/gitver.xml"), """
                <config>
                    <branch pattern="master|main">
                        <strategy>MINOR</strategy>
                        <tagFormat>${artifactId}-${version}</tagFormat>
                        <versionFormat>${version}</versionFormat>
                        %s
                    </branch>
                </config>
                """.formatted(settings));
    }

    private void writePom(String directory, String body) throws IOException {
        var pom = Files.createDirectories(root.resolve(directory)).resolve("pom.xml");
        Files.writeString(pom, "<project><modelVersion>4.0.0</modelVersion>" + body + "</project>");
    }

    private void commit(String message) {
        git.execute("add", ".");
        git.execute("commit", "-m", message);
    }
}
