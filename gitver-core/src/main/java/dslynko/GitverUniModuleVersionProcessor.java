package dslynko;

import com.github.zafarkhaja.semver.Version;
import lombok.RequiredArgsConstructor;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.codehaus.plexus.util.StringUtils;
import dslynko.config.Config;
import dslynko.config.SessionConfig;
import dslynko.utils.Git;
import dslynko.utils.GitLogEntry;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

@Slf4j
@RequiredArgsConstructor
public class GitverUniModuleVersionProcessor {

    @ToString
    private static class VersionWithGitInfo {
        private String tag;
        private String commit;
        private Version version;
    }

    private final Git git;
    private final Config config;
    private final SessionConfig sessionConfig;

    private final Map<String, GitverModule> modules;
    private final GitverModule root;

    private GitLogEntry readLastCommit() {
        var args = new ArrayList<>(List.of("log", "--no-merges", "--pretty=format:%x00%at%x00%H%x00%an%x00%ae%x00%s", "-1", "--", "."));
        config.getExcludePaths().stream().map(":!"::concat).forEach(args::add);
        var line = git.executeAndGetOutput(args.toArray(new String[0]));
        if (line.startsWith("\0")) {
            var split = line.split("\0", 6);
            return new GitLogEntry(
                    0,
                    Instant.ofEpochSecond(Long.parseLong(split[1])),
                    split[2],
                    split[3],
                    split[4],
                    split[5]
            );
        } else {
            return GitLogEntry.EMPTY;
        }
    }

    public Map<String, GitverVersionedModuleInfo> processModules() {
        if (git.isShallow()) {
            log.warn("Shallow clone, versions may be calculated from incomplete history. "
                    + "Fetch it with 'git fetch --unshallow --tags' root={}", git.getRoot());
        }
        var versionedModules = new HashMap<String, GitverVersionedModuleInfo>();
        var versionedRoot = computeRootVersion();
        modules.forEach((gav, module) -> versionedModules.put(gav, versionedRoot.withModule(module)));
        return versionedModules;
    }

    private GitverVersionedModuleInfo computeRootVersion() {
        log.debug("{}: computing module version", root.id());

        var changedFiles = git.changedFiles();
        var changedOpt = changedFiles.stream()
                .map(Git::fixPath)
                .filter(changedFile -> config.getExcludePaths().stream()
                        .noneMatch(excluded -> Git.isInside(changedFile, excluded)))
                .findFirst();

        var lastCommit = GitLogEntry.EMPTY;
        var changed = changedOpt.isPresent();
        if (changed) {
            log.debug("{}: file {} was changed, assuming module is changed", root.id(), changedOpt.get());
        } else {
            lastCommit = readLastCommit();
        }

        var lastReleased = getLastReleased();
        var versionedRoot = new GitverVersionedModuleInfo()
                .setModule(root)
                .setLastCommit(lastCommit);

        if (lastReleased == null) {
            var currentVersion = sessionConfig.isRelease() || StringUtils.isEmpty(config.getSnapshotSuffix()) ?
                    config.getStrategy().increment(git, null, Version.of(0)) :
                    config.getStrategy().increment(git, null, Version.of(0), config.getSnapshotSuffix());

            if (StringUtils.isNotEmpty(config.getBuildMetaFormat())) {
                currentVersion = currentVersion.withBuildMetadata(lastCommit.formatMetadata(config.getBuildMetaFormat()));
            }

            versionedRoot.setCurrentVersion(currentVersion);
        } else {
            versionedRoot.setLastReleasedTag(lastReleased.tag)
                    .setLastReleasedVersion(lastReleased.version)
                    .setLastReleasedCommit(lastReleased.commit);

            if (!changed) {
                changed = !lastReleased.commit.equals(lastCommit.getHash());
                if (changed) {
                    log.debug("{}: module last commit is {}, but last tagged commit is {}:{}, assuming module is changed",
                            root.id(), lastCommit.getHash(), lastReleased.commit, lastReleased.tag);
                }
            }

            if (changed) {
                var currentVersion = sessionConfig.isRelease() || StringUtils.isEmpty(config.getSnapshotSuffix()) ?
                        config.getStrategy().increment(git, lastReleased.commit, lastReleased.version) :
                        config.getStrategy().increment(git, lastReleased.commit, lastReleased.version, config.getSnapshotSuffix());

                if (StringUtils.isNotEmpty(config.getBuildMetaFormat())) {
                    currentVersion = currentVersion.withBuildMetadata(lastCommit.formatMetadata(config.getBuildMetaFormat()));
                }

                versionedRoot.setCurrentVersion(currentVersion);
            } else {
                versionedRoot.setCurrentVersion(lastReleased.version);
            }
        }

        log.debug("{}: {}", root.id(), versionedRoot);
        return versionedRoot;
    }

    private VersionWithGitInfo getLastReleased() {
        var searchPattern = GitverVersionedModuleInfo.convertFormatToPattern(config.getTagFormat(), Map.of(
                "artifactId", Pattern.quote(root.artifactId()),
                "project.artifactId", Pattern.quote(root.artifactId()),
                "groupId", Pattern.quote(root.groupId()),
                "project.groupId", Pattern.quote(root.groupId())
        ));

        var code = git.execute("rev-parse", "HEAD");
        if (code != 0) {
            log.debug("git rev-parse HEAD failed, assuming no commits in repo");
            return null;
        }

        var holder = new AtomicReference<VersionWithGitInfo>();
        git.consumeMergedTags(line -> {
            if (holder.get() != null) {
                log.trace(line);
                return;
            }

            log.debug(line);
            if (!line.isEmpty()) {
                var split = line.split(" ", 2);
                var tag = split[1];
                var commit = split[0];
                var version = GitverVersionedModuleInfo.tryParseVersion(searchPattern, tag);
                if (version != null) {
                    var lr = new VersionWithGitInfo();
                    lr.version = version;
                    lr.commit = commit;
                    lr.tag = tag;
                    log.debug("{}: found released version {}", root.id(), lr);
                    holder.set(lr);
                }
            }
        });

        if (holder.get() != null) {
            return holder.get();
        }

        log.debug("{}: did not found release tag", root.id());
        return null;
    }
}
