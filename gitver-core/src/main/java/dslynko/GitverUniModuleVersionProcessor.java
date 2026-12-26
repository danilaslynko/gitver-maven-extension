package dslynko;

import com.github.zafarkhaja.semver.Version;
import com.google.common.collect.Lists;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.apache.maven.model.Model;
import org.codehaus.plexus.util.StringUtils;
import dslynko.config.Config;
import dslynko.config.SessionConfig;
import dslynko.utils.ConfigUtils;
import dslynko.utils.Git;
import dslynko.utils.GitLogEntry;
import dslynko.utils.GroupArtifactVersion;
import dslynko.utils.PomUtils;

import java.io.File;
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

    private Map<String, GitverMavenModuleInfo> mavenModules;
    @Getter
    private GitverMavenModuleInfo root;

    public GitverUniModuleVersionProcessor(Git git, Config config, SessionConfig sessionConfig, GitverMavenModulesTraverser modulesTraverser, Model model) {
        var projectRoot = ConfigUtils.findProjectRoot(model.getPomFile());

        this.git = git;
        this.config = config;
        this.sessionConfig = sessionConfig;

        this.mavenModules = modulesTraverser.traverseModules(model);
        this.root = findRoot(projectRoot);
    }

    private GitverMavenModuleInfo findRoot(File projectRoot) {
        var rootId = config.getUniVersionRoot();
        if (StringUtils.isEmpty(rootId)) {
            var rootPom = projectRoot;
            if (rootPom.isDirectory()) {
                rootPom = new File(rootPom, "pom.xml");
            }
            if (!rootPom.isFile()) {
                throw new RuntimeException("Did not found pom.xml in " + projectRoot.getAbsolutePath());
            }
            var root = PomUtils.readModel(rootPom);
            rootId = GroupArtifactVersion.of(root).getShort();
        }

        var root = mavenModules.get(rootId);
        if (root == null) {
            throw new RuntimeException("Project " + rootId + " should be used in unified version calculation but is not managed by gitver-extension");
        }
        return root;
    }

    private GitLogEntry readLastCommit() {
        var args = Lists.newArrayList("log", "--no-merges", "--pretty=format:%x00%at%x00%H%x00%an%x00%ae%x00%s", "-1", "--", ".");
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

    private List<String> readChangedFiles() {
        var result = new ArrayList<String>();
        git.consumeLines(line -> {
            log.debug(line);
            if (!line.isEmpty()) {
                if (line.length() > 3) {
                    var filename = line.substring(3);
                    if (filename.contains(" -> ")) {
                        for (var split : filename.split(" -> ")) {
                            result.add(ConfigUtils.unquote(split));
                        }
                    } else {
                        result.add(ConfigUtils.unquote(filename));
                    }
                }
            }
        }, "status", "--porcelain", "--untracked-files=no");
        return result;
    }

    public Map<String, GitverVersionedModuleInfo> processModules() {
        var versionedModules = new HashMap<String, GitverVersionedModuleInfo>();
        var versionedRoot = computeRootVersion();
        mavenModules.forEach((gav, module) -> versionedModules.put(gav, versionedRoot.withModule(module).withOriginalPomFile(module.getModel().getPomFile())));
        return versionedModules;
    }

    private GitverVersionedModuleInfo computeRootVersion() {
        log.debug("{}: computing module version", root.getGroupAndArtifact());

        var changedFiles = readChangedFiles();
        var changedOpt = changedFiles.stream()
                .map(ConfigUtils::fixPath)
                .filter(changedFile -> config.getExcludePaths().stream().noneMatch(changedFile::startsWith))
                .findFirst();

        var lastCommit = GitLogEntry.EMPTY;
        var changed = changedOpt.isPresent();
        if (changed) {
            log.debug("{}: file {} was changed, assuming module is changed", root.getGroupAndArtifact(), changedOpt.get());
        } else {
            lastCommit = readLastCommit();
        }
        root.setLastCommit(lastCommit);

        var lastReleased = getLastReleased();
        var versionedRoot = new GitverVersionedModuleInfo()
                .setModule(root)
                .setLastCommit(lastCommit)
                .setOriginalPomFile(root.getModel().getPomFile());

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
                            root.getGroupAndArtifact(), lastCommit.getHash(), lastReleased.commit, lastReleased.tag);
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

        log.debug("{}: {}", root.getGroupAndArtifact(), versionedRoot);
        return versionedRoot;
    }

    private VersionWithGitInfo getLastReleased() {
        var searchPattern = GitverVersionedModuleInfo.convertFormatToPattern(config.getTagFormat(), Map.of(
                "artifactId", Pattern.quote(root.getGav().getArtifactId()),
                "project.artifactId", Pattern.quote(root.getGav().getArtifactId()),
                "groupId", Pattern.quote(root.getGav().getGroupId()),
                "project.groupId", Pattern.quote(root.getGav().getGroupId())
        ));

        var code = git.execute("rev-parse", "HEAD");
        if (code != 0) {
            log.debug("git rev-parse HEAD failed, assuming no commits in repo");
            return null;
        }

        var holder = new AtomicReference<VersionWithGitInfo>();
        git.consumeLines(line -> {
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
                    log.debug("{}: found released version {}", root.getGroupAndArtifact(), lr);
                    holder.set(lr);
                }
            }
        }, "for-each-ref", "--sort=-taggerdate", "--format", "%(*objectname) %(refname:short)", "refs/tags", "--merged");

        if (holder.get() != null) {
            return holder.get();
        }

        log.debug("{}: did not found release tag", root.getGroupAndArtifact());
        return null;
    }
}
