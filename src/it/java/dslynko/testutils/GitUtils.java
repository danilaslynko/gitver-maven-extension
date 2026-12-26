package dslynko.testutils;

import dslynko.utils.Git;

import static org.assertj.core.api.Assertions.assertThat;

public class GitUtils {


    public static String getLastCommit(Git git) {
        return git.executeAndGetOutput("log", "-1", "--pretty=%H").trim();
    }

    public static void assertTagPointsOnCommit(Git git, String tag, String commit) {
        var tagCommit = git.executeAndGetOutput("rev-parse", "refs/tags/" + tag + "^{commit}");
        assertThat(tagCommit.trim()).isEqualTo(commit);
    }

    public static void assertNoTagExists(Git git, String tag) {
        var status = git.execute("rev-parse", "-q", "--verify", "refs/tags/" + tag + "^{commit}");
        assertThat(status)
                .withFailMessage("Expected git rev-parse -q --verify command to return non-zero status")
                .isNotEqualTo(0);
    }
}
