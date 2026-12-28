package dslynko;

import dslynko.utils.Git;
import org.apache.maven.execution.DefaultMavenExecutionRequest;
import org.apache.maven.execution.DefaultMavenExecutionResult;
import org.apache.maven.execution.MavenSession;
import org.eclipse.aether.RepositorySystemSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class GitverVersioningTest {

    private static final String SUBPROJECTS =
            "<subprojects><subproject>a</subproject><subproject>b</subproject></subprojects>";
    private static final String PARENT = "<parent><groupId>example</groupId><artifactId>root</artifactId></parent>";
    private static final String GROUP = "<groupId>example</groupId>";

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
        writePom("", "<artifactId>root</artifactId><groupId>example</groupId>");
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
        writePom("", "<artifactId>root</artifactId><groupId>example</groupId>");
        commit("Initial commit");
        git.execute("tag", "-a", "root-1.0.0", "-m", "Release");

        Files.writeString(root.resolve("new-file.txt"), "new content");
        git.execute("add", ".");
        assertThat(calculate("")).isEqualTo("1.1.0-SNAPSHOT+alpha.0.null");

        commit("Add new feature");
        var commit = git.executeAndGetOutput("log", "-1", "--pretty=%at000.%H");
        assertThat(calculate("")).isEqualTo("1.1.0-SNAPSHOT+alpha." + commit.substring(0, commit.indexOf('.') + 8));
    }

    /**
     * Меняется только модуль a, поэтому растут его версия и версия зависимого b, а корень остаётся на месте.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("coordinates")
    void shouldVersionModulesIndependently(String name, String subprojects, String parent, String dependencyGroup)
            throws IOException {
        writeConfig("<snapshotSuffix/>");
        writePom("", GROUP + "<artifactId>root</artifactId><packaging>pom</packaging>" + subprojects);
        writePom("a", parent + "<artifactId>a</artifactId>");
        writePom("b", parent + "<artifactId>b</artifactId><dependencies><dependency>" + dependencyGroup
                + "<artifactId>a</artifactId></dependency></dependencies>");
        commit("Initial commit");
        for (var tag : List.of("root-1.0.0", "a-3.0.0", "b-5.0.0")) {
            git.execute("tag", "-a", tag, "-m", "Release");
        }
        Files.writeString(root.resolve("a/test.txt"), "new content");
        commit("Module A change");

        assertThat(List.of(calculate(""), calculate("a"), calculate("b"))).containsExactly("1.0.0", "3.1.0", "5.1.0");
    }

    static Stream<Arguments> coordinates() {
        return Stream.of(
                Arguments.of("explicit", SUBPROJECTS, PARENT, GROUP),
                Arguments.of("discovered subprojects", "", PARENT, GROUP),
                Arguments.of("empty parent", SUBPROJECTS, "<parent/>", GROUP),
                Arguments.of("parent by relative path", SUBPROJECTS,
                        "<parent><relativePath>..</relativePath></parent>", GROUP),
                Arguments.of("dependency without groupId", SUBPROJECTS, PARENT, ""),
                Arguments.of("dependency with project.groupId", SUBPROJECTS, PARENT,
                        "<groupId>${project.groupId}</groupId>"));
    }

    private String calculate(String module) {
        var request = new DefaultMavenExecutionRequest();
        request.setPom(root.resolve("pom.xml").toFile());
        request.setUserProperties(new Properties());
        request.setSystemProperties(new Properties());
        var versioning = new GitverVersioning();
        versioning.afterSessionStart(new MavenSession(
                null, (RepositorySystemSession) null, request, new DefaultMavenExecutionResult()));
        return versioning.versionFor(root.resolve(module).resolve("pom.xml"));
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
        Files.writeString(pom, "<project><modelVersion>4.1.0</modelVersion>" + body + "</project>");
    }

    private void commit(String message) {
        git.execute("add", ".");
        git.execute("commit", "-m", message);
    }
}
