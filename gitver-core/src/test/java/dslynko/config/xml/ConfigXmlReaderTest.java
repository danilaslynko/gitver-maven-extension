package dslynko.config.xml;

import dslynko.config.IncrementStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConfigXmlReaderTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldReadBranchesAndCommonSettings() throws IOException {
        var root = read("""
                <?xml version="1.0" encoding="UTF-8"?>
                <!-- comment -->
                <config xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="a b">
                    <branch pattern="main,
                                     release/.*">
                        <strategy> MINOR </strategy>
                        <snapshotSuffix/>
                        <tagFormat>${artifactId}-${version}</tagFormat>
                        <unknown><tagFormat>ignored</tagFormat></unknown>
                        <releaseLifecycleGoal> deploy </releaseLifecycleGoal>
                    </branch>
                    <tagMessage>release<!-- comment --> <![CDATA[<${version}>]]> &amp; more</tagMessage>
                    <branch pattern=".*" typo="x"/>
                    <excludePaths>docs, samples ,,</excludePaths>
                </config>
                """);

        assertThat(root.getBranch()).extracting(BranchXml::getPatterns)
                .containsExactly(List.of("main", "release/.*"), List.of(".*"));
        var main = root.getBranch().getFirst().getConfig();
        assertThat(main.getStrategy()).isEqualTo(IncrementStrategy.MINOR);
        assertThat(main.getSnapshotSuffix()).isEmpty();
        assertThat(main.getTagFormat()).isEqualTo("${artifactId}-${version}");
        assertThat(main.getForbidRelease()).isNull();
        assertThat(main.getReleaseLifecycleGoal()).isEqualTo("deploy");
        assertThat(root.getConfig().getReleaseLifecycleGoal()).isNull();
        assertThat(root.getUnknownNames()).containsExactly("unknown", "typo");
        assertThat(root.getConfig().getSnapshotSuffix()).isNull();
        assertThat(root.getConfig().getTagMessage()).isEqualTo("release <${version}> & more");
        assertThat(root.getConfig().getExcludePaths()).containsExactly("docs", "samples");
    }

    @ParameterizedTest
    @CsvSource({"<uniVersion/>,true", "<uniVersion></uniVersion>,true", "<uniVersion>TRUE</uniVersion>,true",
            "'<uniVersion>\n  true\n</uniVersion>',true", "<uniVersion> false </uniVersion>,false", "'',"})
    void shouldReadFlags(String xml, Boolean expected) throws IOException {
        assertThat(read("<config>" + xml + "</config>").getConfig().getUniVersion()).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "<config><tagMessage>", "<config/><config/>",
            "<config><forbidRelease>ture</forbidRelease></config>",
            "<config><releaseLifecycleGoal>install deploy</releaseLifecycleGoal></config>",
            "<config><branch><strategy>MINOR</strategy></branch></config>",
            "<config><branch pattern='x'><strategy>minor</strategy></branch></config>"})
    void shouldNameFileWhenConfigIsInvalid(String xml) {
        assertThatThrownBy(() -> read(xml)).isInstanceOf(RuntimeException.class).hasMessageContaining("gitver.xml");
    }

    private ConfigRootXml read(String xml) throws IOException {
        return ConfigXmlReader.read(Files.writeString(tempDir.resolve("gitver.xml"), xml).toFile());
    }
}
