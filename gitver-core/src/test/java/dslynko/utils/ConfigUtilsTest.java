package dslynko.utils;

import dslynko.config.SessionConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ConfigUtilsTest {

    @Test
    void shouldMergeExcludePathsOfMatchingBranches(@TempDir Path root) throws IOException {
        Files.writeString(Files.createDirectory(root.resolve(".mvn")).resolve("gitver.xml"), """
                <config>
                    <branch pattern="main">
                        <strategy>MINOR</strategy>
                        <excludePaths>docs, samples\\demo</excludePaths>
                    </branch>
                    <branch pattern="release/.*">
                        <excludePaths>other</excludePaths>
                    </branch>
                    <excludePaths>common, docs</excludePaths>
                </config>
                """);

        var config = ConfigUtils.readXmlConfig(new SessionConfig().setBranch("main"), root.toFile());

        assertThat(config.getExcludePaths()).containsExactly("docs", "samples/demo", "common");
    }
}
