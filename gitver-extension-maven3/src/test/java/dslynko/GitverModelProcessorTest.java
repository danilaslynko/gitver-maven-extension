package dslynko;

import org.apache.maven.model.Dependency;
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

class GitverModelProcessorTest {

    private static final String POM = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <groupId>dslynko.test</groupId>
                <artifactId>test-project</artifactId>
                <version>1.0.0</version>
                <dependencies>%s</dependencies>
            </project>
            """;

    private static final String DEPENDENCY = """
            <dependency>
                <groupId>org.apache.commons</groupId>
                <artifactId>commons-text</artifactId>
                <version>1.15.0</version>
            </dependency>
            """;

    @TempDir
    Path tempDir;

    private File pom;
    private GitverModelProcessor processor;

    @BeforeEach
    void setUp() throws IOException {
        var git = Git.init(tempDir.toFile());
        Files.createDirectory(tempDir.resolve(".mvn"));
        Files.writeString(tempDir.resolve(".mvn/gitver.xml"), """
                <config>
                    <branch pattern="master|main">
                        <strategy>MINOR</strategy>
                        <snapshotSuffix/>
                        <tagFormat>${artifactId}-${version}</tagFormat>
                    </branch>
                    <versionFormat>${version}</versionFormat>
                </config>
                """);
        pom = tempDir.resolve("pom.xml").toFile();
        Files.writeString(pom.toPath(), POM.formatted(""));
        Files.writeString(tempDir.resolve(".gitignore"), GitverVersioning.GITVER_POM_FILENAME);
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");

        processor = new GitverModelProcessor(new GitverVersioning());
        processor.setDelegatedModelProcessor(List.of(new DefaultModelProcessor()
                .setModelLocator(new DefaultModelLocator())
                .setModelReader(new DefaultModelReader())));
    }

    @Test
    void shouldReuseModelWhilePomIsUnchanged() throws IOException {
        var first = read();
        var second = read();

        assertThat(second.getVersion()).isEqualTo(first.getVersion());
        assertThat(second.getPomFile()).isEqualTo(first.getPomFile());
    }

    @Test
    void shouldRereadModelAfterPomChange() throws IOException {
        assertThat(read().getDependencies()).isEmpty();

        // Без сессии (m2e) процессор живёт, пока жив IDE, и pom перечитывается после каждой правки
        Files.writeString(pom.toPath(), POM.formatted(DEPENDENCY));

        assertThat(read().getDependencies())
                .extracting(Dependency::getArtifactId)
                .containsExactly("commons-text");
        assertThat(tempDir.resolve(GitverVersioning.GITVER_POM_FILENAME)).content().contains("commons-text");
    }

    private Model read() throws IOException {
        return processor.read(pom, Map.of(ModelProcessor.SOURCE, new FileModelSource(pom)));
    }
}
