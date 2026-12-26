package dslynko;

import com.github.zafarkhaja.semver.Version;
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

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@RequiredArgsConstructor
public class GitverSeparateModuleVersionProcessor {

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
    private LinkedHashMap<String, String> tagsWithCommits;
    private List<String> changedFiles;

    public GitverSeparateModuleVersionProcessor(Git git, Config config, SessionConfig sessionConfig, GitverMavenModulesTraverser modulesTraverser, Model model) {
        this.git = git;
        this.config = config;
        this.sessionConfig = sessionConfig;

        this.mavenModules = modulesTraverser.traverseModules(model);
        this.changedFiles = readChangedFiles();

        var code = git.execute("rev-parse", "HEAD");
        if (code != 0) {
            log.debug("git rev-parse HEAD failed, assuming no commits in repo");
            this.tagsWithCommits = new LinkedHashMap<>();
        } else {
            this.tagsWithCommits = readTagsWithCommits();
            readProjectsLastCommits();
        }
    }

    private void readProjectsLastCommits() {
        var batchSize = 500;
        var processed = new AtomicInteger(0);

        var moduleForIterating = mavenModules.values().stream().filter(module -> {
            for (var changedFile : changedFiles) {
                if (module.getExcludedPaths().stream().noneMatch(changedFile::startsWith) && changedFile.startsWith(module.getGitRootRelativePath())) {
                    log.debug("{}: won't search for last commit because module has uncommited changes, file {} was changed", module.getGroupAndArtifact(), changedFile);
                    return false;
                }
            }
            return true;
        }).collect(Collectors.toCollection(ArrayList::new));

        var files = new ArrayList<String>();
        var commitInfo = new AtomicReference<GitLogEntry>();
        var count = new AtomicInteger(batchSize); // start with batch size to pass while condition at first iteration

        while (!moduleForIterating.isEmpty() && count.get() == batchSize) {
            count.set(0);
            git.consumeLines(line -> {
                if (moduleForIterating.isEmpty()) {
                    log.trace(line);
                    return;
                }
                log.debug(line);

                if (line.startsWith("\0")) {
                    var split = line.split("\0", 6);
                    commitInfo.set(new GitLogEntry(
                            processed.get() + count.get(),
                            Instant.ofEpochSecond(Long.parseLong(split[1])),
                            split[2],
                            split[3],
                            split[4],
                            split[5]
                    ));
                } else if (!line.isEmpty()) {
                    Arrays.stream(line.split("\t")).skip(1).map(ConfigUtils::unquote).forEach(files::add);
                } else {
                    if (commitInfo.get() != null) {
                        count.incrementAndGet();

                        for (var file : files) {
                            for (var iter = moduleForIterating.iterator(); iter.hasNext(); ) {
                                var module = iter.next();
                                if (module.getExcludedPaths().stream().noneMatch(file::startsWith) && file.startsWith(module.getGitRootRelativePath())) {
                                    log.debug("{}: found last commit {}", module.getGroupAndArtifact(), commitInfo.get());
                                    module.setLastCommit(commitInfo.get());
                                    iter.remove();
                                }
                            }
                        }
                    }

                    commitInfo.set(null);
                    files.clear();
                }
            }, "log", "--no-merges", "--name-status", "--find-renames", "--pretty=format:%x00%at%x00%H%x00%an%x00%ae%x00%s", "-n", String.valueOf(batchSize), "--skip", String.valueOf(processed));

            if (commitInfo.get() != null) {
                count.incrementAndGet();

                for (var file : files) {
                    for (var iter = moduleForIterating.iterator(); iter.hasNext(); ) {
                        var module = iter.next();
                        if (module.getExcludedPaths().stream().noneMatch(file::startsWith) && file.startsWith(module.getGitRootRelativePath())) {
                            log.debug("{}: found last commit {}", module.getGroupAndArtifact(), commitInfo.get());
                            module.setLastCommit(commitInfo.get());
                            iter.remove();
                        }
                    }
                }
            }

            commitInfo.set(null);
            files.clear();

            processed.addAndGet(count.get());
        }
    }

    private LinkedHashMap<String, String> readTagsWithCommits() {
        var tags = new LinkedHashMap<String, String>();
        git.consumeLines(line -> {
            log.debug(line);
            if (!line.isEmpty()) {
                var split = line.split(" ", 2);
                tags.put(split[1], split[0]);
            }
        }, "for-each-ref", "--sort=-taggerdate", "--format", "%(*objectname) %(refname:short)", "refs/tags", "--merged");
        return tags;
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
        var managed = new HashMap<String, GitverVersionedModuleInfo>();
        mavenModules.forEach((gav, model) -> computeModuleVersion(gav, model, managed));
        return managed;
    }

    private void computeModuleVersion(String groupAndArtifact, GitverMavenModuleInfo module, Map<String, GitverVersionedModuleInfo> managed) {
        if (managed.containsKey(groupAndArtifact)) {
            return;
        }

        log.debug("{}: computing module version", groupAndArtifact);
        managed.put(groupAndArtifact, null); // circular dependency guard

        var lastCommit = module.getLastCommit();
        var lastCommitDescription = "itself";
        if (module.getModel().getParent() != null) {
            var parent = processDep(groupAndArtifact, GroupArtifactVersion.of(module.getModel().getParent()).getShort(), managed);
            if (parent != null && parent.getLastCommit().getIndex() < lastCommit.getIndex()) {
                lastCommit = parent.getLastCommit();
                lastCommitDescription = "through parent " + parent.getModule().getGroupAndArtifact();
            }
        }

        for (var dependency : module.getModel().getDependencies()) {
            var dep = processDep(groupAndArtifact, GroupArtifactVersion.of(dependency).getShort(), managed);
            if (dep != null && dep.getLastCommit().getIndex() < lastCommit.getIndex()) {
                lastCommit = dep.getLastCommit();
                lastCommitDescription = "through dependency " + dep.getModule().getGroupAndArtifact();
            }
        }

        for (var profile : module.getModel().getProfiles()) {
            for (var dependency : profile.getDependencies()) {
                var dep = processDep(groupAndArtifact, GroupArtifactVersion.of(dependency).getShort(), managed);
                if (dep != null && dep.getLastCommit().getIndex() < lastCommit.getIndex()) {
                    lastCommit = dep.getLastCommit();
                    lastCommitDescription = "through dependency " + dep.getModule().getGroupAndArtifact() + " in profile " + profile.getId();
                }
            }
        }

        var lastReleased = getLastReleased(module);
        var gitver = new GitverVersionedModuleInfo()
                .setModule(module)
                .setLastCommit(lastCommit)
                .setOriginalPomFile(module.getModel().getPomFile());

        if (lastReleased == null) {
            var currentVersion = sessionConfig.isRelease() || StringUtils.isEmpty(config.getSnapshotSuffix()) ?
                    config.getStrategy().increment(git, null, Version.of(0)) :
                    config.getStrategy().increment(git, null, Version.of(0), config.getSnapshotSuffix());

            if (StringUtils.isNotEmpty(config.getBuildMetaFormat())) {
                currentVersion = currentVersion.withBuildMetadata(lastCommit.formatMetadata(config.getBuildMetaFormat()));
            }

            gitver.setCurrentVersion(currentVersion);
        } else {
            gitver.setLastReleasedTag(lastReleased.tag)
                    .setLastReleasedVersion(lastReleased.version)
                    .setLastReleasedCommit(lastReleased.commit);

            var changed = StringUtils.isNotEmpty(lastCommit.getHash()) && !lastCommit.getHash().equals(lastReleased.commit);
            if (!changed) {
                for (var changedFile : changedFiles) {
                    if (module.getExcludedPaths().stream().noneMatch(changedFile::startsWith) && changedFile.startsWith(module.getGitRootRelativePath())) {
                        log.debug("{}: file {} was changed, assuming module is changed", module.getGroupAndArtifact(), changedFile);
                        changed = true;
                        break;
                    }
                }
            } else {
                log.debug("{}: module last commit is {} ({}), but last tagged commit is {}:{}, assuming module is changed",
                        groupAndArtifact, lastCommit.getHash(), lastCommitDescription, lastReleased.commit, lastReleased.tag);
            }

            if (changed) {
                var currentVersion = sessionConfig.isRelease() || StringUtils.isEmpty(config.getSnapshotSuffix()) ?
                        config.getStrategy().increment(git, lastReleased.commit, lastReleased.version) :
                        config.getStrategy().increment(git, lastReleased.commit, lastReleased.version, config.getSnapshotSuffix());

                if (StringUtils.isNotEmpty(config.getBuildMetaFormat())) {
                    currentVersion = currentVersion.withBuildMetadata(lastCommit.formatMetadata(config.getBuildMetaFormat()));
                }

                gitver.setCurrentVersion(currentVersion);
            } else {
                gitver.setCurrentVersion(lastReleased.version);
            }
        }

        log.debug("{}: {}", groupAndArtifact, gitver);
        managed.put(groupAndArtifact, gitver);
    }

    private GitverVersionedModuleInfo processDep(String project, String dependency, Map<String, GitverVersionedModuleInfo> managed) {
        if (!mavenModules.containsKey(dependency)) {
            return null;
        }

        if (managed.containsKey(dependency) && managed.get(dependency) == null) {
            throw new RuntimeException("Circular dependency detected for " + project + " -> " + dependency);
        }

        if (!managed.containsKey(dependency)) {
            computeModuleVersion(dependency, mavenModules.get(dependency), managed);
        }

        return managed.get(dependency);
    }

    private VersionWithGitInfo getLastReleased(GitverMavenModuleInfo module) {
        var searchPattern = GitverVersionedModuleInfo.convertFormatToPattern(config.getTagFormat(), Map.of(
                "artifactId", Pattern.quote(module.getGav().getArtifactId()),
                "project.artifactId", Pattern.quote(module.getGav().getArtifactId()),
                "groupId", Pattern.quote(module.getGav().getGroupId()),
                "project.groupId", Pattern.quote(module.getGav().getGroupId())
        ));

        for (var tag : tagsWithCommits.entrySet()) {
            var version = GitverVersionedModuleInfo.tryParseVersion(searchPattern, tag.getKey());
            if (version != null) {
                var lr = new VersionWithGitInfo();
                lr.version = version;
                lr.commit = tag.getValue();
                lr.tag = tag.getKey();
                log.debug("{}: found released version {}", module.getGroupAndArtifact(), lr);
                return lr;
            }
        }
        log.debug("{}: did not found release tag", module.getGroupAndArtifact());
        return null;
    }
}
