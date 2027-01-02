package dslynko;

import dslynko.utils.Git;
import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.util.Optional;

@Slf4j
public class GitverRelease {
    public static final String SHALLOW_REPOSITORY = "Repository is a shallow clone, release tags and commits beyond its history "
            + "are invisible and versions may restart from 0. Fetch the full history with 'git fetch --unshallow --tags'";

    public static Optional<String> check(File directory, boolean forbidden) {
        if (forbidden) {
            return Optional.of("Releases are forbidden on this branch");
        }
        var git = new Git(directory);
        if (git.isShallow()) {
            return Optional.of(SHALLOW_REPOSITORY);
        }
        if (!git.changedFiles().isEmpty()) {
            return Optional.of("Repository contains uncommitted changes");
        }
        return Optional.empty();
    }

    public static void tag(File directory, String moduleId, String tag, String message, String commit) {
        var git = new Git(directory);
        var ref = "refs/tags/" + tag;
        if (git.execute("rev-parse", "-q", "--verify", ref + "^{commit}") == 0) {
            log.info("Tag '{}' already exists, skipping creation", tag);
            return;
        }
        if (git.isShallow()) {
            throw new IllegalStateException(SHALLOW_REPOSITORY + ", unable to tag " + moduleId);
        }
        if (commit == null || commit.isEmpty()) {
            throw new IllegalStateException(moduleId + " or its dependencies have uncommitted changes, unable to tag");
        }

        log.info("Creating tag '{}' with message '{}'", tag, message);
        git.execute("tag", "-a", tag, "-m", message, commit);
        git.execute("push", "origin", ref);
    }
}
