package dslynko.testutils;

import org.apache.maven.shared.verifier.Verifier;

import java.io.File;

public class VerifierUtils {
    public static void cleanMvnLog(Verifier verifier) {
        if (verifier != null)
            new File(verifier.getBasedir(), verifier.getLogFileName()).delete();
    }

    public static void assertVersionCalculated(Verifier verifier, String module, String version) throws Exception {
        assertTextInLog(verifier, ":" + module + ": set version to " + version);
    }

    public static void assertTextInLog(Verifier verifier, String text) throws Exception {
        var lines = verifier.loadFile(verifier.getBasedir(), verifier.getLogFileName(), false);
        if (lines.stream().noneMatch(line -> line.contains(text))) {
            throw new AssertionError("Full log:%n%s%nExpected text in log file: %s. ".formatted(String.join(System.lineSeparator(), lines), text));
        }
    }

    public static void assertTextNotInLog(Verifier verifier, String text) throws Exception {
        var lines = verifier.loadFile(verifier.getBasedir(), verifier.getLogFileName(), false);
        if (lines.stream().anyMatch(line -> line.contains(text))) {
            throw new AssertionError("Text should not be present in log file: %s".formatted(text));
        }
    }
}
