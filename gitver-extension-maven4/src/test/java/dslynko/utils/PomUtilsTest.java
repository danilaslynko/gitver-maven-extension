package dslynko.utils;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PomUtilsTest {

    private static final String MODEL_4_1_0 = "<modelVersion>4.1.0</modelVersion>";
    private static final String POM_PACKAGING = "<packaging>pom</packaging>";

    @TempDir
    Path root;

    @BeforeEach
    void setUp() throws IOException {
        write("a/pom.xml", MODEL_4_1_0 + "<parent/><artifactId>a</artifactId>");
        Files.createDirectory(root.resolve("docs"));
    }

    @Test
    void shouldDiscoverSubprojects() throws IOException {
        assertThat(modules(MODEL_4_1_0 + POM_PACKAGING)).containsExactly(root.resolve("a/pom.xml").toFile());
    }

    @Test
    void shouldDiscoverSubprojectsWhenModelVersionComesFromNamespace() throws IOException {
        assertThat(modules(POM_PACKAGING)).containsExactly(root.resolve("a/pom.xml").toFile());
    }

    @Test
    void shouldNotDiscoverSubprojectsWhenMavenDoesNot() throws IOException {
        assertThat(modules(MODEL_4_1_0 + POM_PACKAGING + "<subprojects/>")).isEmpty();
        assertThat(modules(MODEL_4_1_0 + POM_PACKAGING + "<modules/>")).isEmpty();
        assertThat(modules(MODEL_4_1_0)).isEmpty();
        assertThat(modules("<modelVersion>4.0.0</modelVersion>" + POM_PACKAGING)).isEmpty();
    }

    @Test
    void shouldInferParentCoordinatesThroughSeveralLevels() throws IOException {
        write("pom.xml", MODEL_4_1_0 + "<groupId>g</groupId><artifactId>root</artifactId>" + POM_PACKAGING);
        write("a/pom.xml", MODEL_4_1_0 + "<parent/><artifactId>a</artifactId>" + POM_PACKAGING);
        var leaf = write("a/leaf/pom.xml", MODEL_4_1_0 + "<parent/><artifactId>leaf</artifactId>");

        var model = PomUtils.readModel(leaf);

        assertThat(GroupArtifactVersion.of(model).getShort()).isEqualTo("g:leaf");
        assertThat(GroupArtifactVersion.of(model.getParent()).getShort()).isEqualTo("g:a");
        assertThat(model.getVersion()).isNull();
    }

    @Test
    void shouldNotInferParentWhenLookupIsDisabledOrCoordinatesDiffer() throws IOException {
        write("pom.xml", MODEL_4_1_0 + "<groupId>g</groupId><artifactId>root</artifactId>" + POM_PACKAGING);

        var disabled = PomUtils.readModel(write("a/pom.xml",
                "<parent><artifactId>root</artifactId><relativePath/></parent><artifactId>a</artifactId>"));
        assertThat(disabled.getParent().getGroupId()).isNull();

        var different = PomUtils.readModel(write("a/pom.xml",
                "<parent><artifactId>other</artifactId></parent><artifactId>a</artifactId>"));
        assertThat(different.getParent().getGroupId()).isNull();
    }

    @Test
    void shouldFailOnParentCycle() throws IOException {
        var pom = write("a/pom.xml",
                "<parent><relativePath>pom.xml</relativePath></parent><artifactId>a</artifactId>");

        assertThatThrownBy(() -> PomUtils.readModel(pom)).hasMessageContaining("cycle");
    }

    private Set<File> modules(String body) throws IOException {
        return PomUtils.getProjectModules(PomUtils.readModel(write("pom.xml", body)));
    }

    private File write(String path, String body) throws IOException {
        var pom = root.resolve(path);
        Files.createDirectories(pom.getParent());
        Files.writeString(pom, "<project xmlns=\"http://maven.apache.org/POM/4.1.0\">" + body + "</project>");
        return pom.toFile();
    }
}
