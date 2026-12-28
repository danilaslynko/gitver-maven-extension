package dslynko.testutils;

import static org.assertj.core.api.Assertions.assertThat;

public class MavenAssertions {

    public static void assertVersionCalculated(MavenRunner maven, String module, String version) {
        assertTextInLog(maven, ":" + module + ": set version to " + version);
    }

    public static void assertTextInLog(MavenRunner maven, String text) {
        assertThat(maven.getLog()).contains(text);
    }

    public static void assertTextNotInLog(MavenRunner maven, String text) {
        assertThat(maven.getLog()).doesNotContain(text);
    }
}
