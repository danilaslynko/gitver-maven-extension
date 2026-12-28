package dslynko;

import dslynko.config.Config;
import dslynko.utils.Git;
import dslynko.utils.PomUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GitverMavenModulesTraverserTest {

    private static final String PARENT = """
            <parent><groupId>example</groupId><artifactId>root</artifactId><version>1</version></parent>
            """;

    @TempDir
    Path root;

    @Test
    void shouldResolvePropertiesInDependencyCoordinates() throws IOException {
        writePom("", """
                <groupId>example</groupId><artifactId>root</artifactId><version>1</version><packaging>pom</packaging>
                <modules><module>a</module><module>b</module></modules>
                <properties><lib.group>${project.groupId}</lib.group><lib.name>overridden</lib.name></properties>
                """);
        writePom("a", PARENT + "<artifactId>a</artifactId>");
        writePom("b", PARENT + "<artifactId>b</artifactId><properties><lib.name>a</lib.name></properties><dependencies>"
                + dependency("${project.groupId}", "a")
                + dependency("${project.parent.groupId}", "a")
                + dependency("${lib.group}", "${lib.name}")
                + dependency("${unknown}", "a")
                + "</dependencies>");

        assertThat(describe().get("example:b").dependencies())
                .containsExactly("example:root", "example:a", "example:a", "example:a", "${unknown}:a");
    }

    @Test
    void shouldFollowManagedDependenciesOfBomButNotOfParent() throws IOException {
        var managed = "<dependencyManagement><dependencies>" + dependency("example", "a")
                + "</dependencies></dependencyManagement>";
        writePom("", """
                <groupId>example</groupId><artifactId>root</artifactId><version>1</version><packaging>pom</packaging>
                <modules><module>a</module><module>bom</module></modules>
                """ + managed);
        writePom("a", PARENT + "<artifactId>a</artifactId>");
        writePom("bom", PARENT + "<artifactId>bom</artifactId><packaging>pom</packaging>" + managed);

        var modules = describe();

        assertThat(modules.get("example:bom").dependencies()).containsExactly("example:root", "example:a");
        assertThat(modules.get("example:root").dependencies()).isEmpty();
    }

    private Map<String, GitverModule> describe() {
        var git = Git.init(root.toFile());
        var traverser = new GitverMavenModulesTraverser(root.toFile(), git, new Config());
        var model = PomUtils.readModel(root.resolve("pom.xml").toFile());
        return traverser.describeModules(traverser.traverseModules(model));
    }

    private static String dependency(String groupId, String artifactId) {
        return "<dependency><groupId>" + groupId + "</groupId><artifactId>" + artifactId + "</artifactId></dependency>";
    }

    private void writePom(String directory, String body) throws IOException {
        var pom = Files.createDirectories(root.resolve(directory)).resolve("pom.xml");
        Files.writeString(pom, "<project><modelVersion>4.0.0</modelVersion>" + body + "</project>");
    }
}
