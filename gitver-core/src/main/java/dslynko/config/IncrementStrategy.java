package dslynko.config;

import com.github.zafarkhaja.semver.Version;
import dslynko.utils.Git;

public enum IncrementStrategy {
    PATCH,
    PATCH_COMMIT_DISTANCE,
    MINOR,
    MINOR_COMMIT_DISTANCE,
    MAJOR,
    MAJOR_COMMIT_DISTANCE,
    PRERELEASE,
    ;

    public Version increment(Git git, String taggedCommit, Version version, String... preRelease) {
        return switch (this) {
            case PATCH -> version.nextPatchVersion(preRelease);
            case PATCH_COMMIT_DISTANCE -> {
                var distance = countCommitsDistance(git, taggedCommit);
                yield distance == 0 ? version : version.nextPatchVersion(version.patchVersion() + distance, preRelease);
            }
            case MINOR -> version.nextMinorVersion(preRelease);
            case MINOR_COMMIT_DISTANCE -> {
                var distance = countCommitsDistance(git, taggedCommit);
                yield distance == 0 ? version : version.nextMinorVersion(version.minorVersion() + distance, preRelease);
            }
            case MAJOR -> version.nextMajorVersion(preRelease);
            case MAJOR_COMMIT_DISTANCE -> {
                var distance = countCommitsDistance(git, taggedCommit);
                yield distance == 0 ? version : version.nextMajorVersion(version.majorVersion() + distance, preRelease);
            }
            case PRERELEASE -> version.nextPreReleaseVersion(preRelease);
        };
    }

    private static int countCommitsDistance(Git git, String taggedCommit) {
        var upToHead = taggedCommit == null || taggedCommit.isEmpty() ? "HEAD" : taggedCommit + "..HEAD";
        var str = git.executeAndGetOutput("rev-list", "--count", upToHead);
        if (str == null || str.isEmpty()) {
            return 0;
        }
        return Integer.parseInt(str);
    }
}
