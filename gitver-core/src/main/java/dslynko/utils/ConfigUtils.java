package dslynko.utils;

import lombok.extern.slf4j.Slf4j;
import org.codehaus.plexus.util.StringUtils;
import dslynko.config.Config;
import dslynko.config.SessionConfig;
import dslynko.config.xml.ConfigXmlReader;

import java.io.File;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.stream.Collectors;

@Slf4j
public class ConfigUtils {

    public static final String GITVER_RELEASE_PROPERTY = "gitver-extension.release";
    public static final String GITVER_BRANCH_PROPERTY = "gitver-extension.branch";
    public static final String GITVER_RELEASE_LIFECYCLE_GOAL_PROPERTY = "gitver-extension.releaseLifecycleGoal";
    public static final String GITVER_CI_BRANCH_DETECTION_PROPERTY = "gitver-extension.ciBranchDetection";

    public static File findProjectRoot(File pomFile) {
        var current = pomFile.getParentFile();
        while (current != null) {
            var mvnDir = new File(current, ".mvn");
            if (mvnDir.exists()) {
                return mvnDir.getParentFile();
            }
            current = current.getParentFile();
        }
        throw new RuntimeException("Can not find root directory for pom " + pomFile);
    }

    public static Config readXmlConfig(SessionConfig sessionConfig, File projectRoot) {
        var result = new Config();
        var configFile = new File(new File(projectRoot, ".mvn"), "gitver.xml");
        if (!configFile.exists()) {
            return result;
        }

        var root = ConfigXmlReader.read(configFile);

        var strategiesByPattern = new LinkedHashMap<String, String>();
        for (var branchConfig : root.getBranch()) {
            if (branchConfig.getConfig().getStrategy() != null) {
                for (var branchConfigPattern : branchConfig.getPatterns()) {
                    strategiesByPattern.put(branchConfigPattern, branchConfig.getConfig().getStrategy().name());
                }
            }

            if (branchConfig.getPatterns().stream().anyMatch(sessionConfig.getBranch()::matches)) {
                if (branchConfig.getConfig().getStrategy() != null) {
                    result.setStrategy(branchConfig.getConfig().getStrategy());
                }
                if (branchConfig.getConfig().getVersionFormat() != null) {
                    result.setVersionFormat(branchConfig.getConfig().getVersionFormat());
                }
                if (branchConfig.getConfig().getTagFormat() != null) {
                    result.setTagFormat(branchConfig.getConfig().getTagFormat());
                }
                if (branchConfig.getConfig().getTagMessage() != null) {
                    result.setTagMessage(branchConfig.getConfig().getTagMessage());
                }
                if (branchConfig.getConfig().getSnapshotSuffix() != null) {
                    result.setSnapshotSuffix(branchConfig.getConfig().getSnapshotSuffix());
                }
                if (branchConfig.getConfig().getBuildMetaFormat() != null) {
                    result.setBuildMetaFormat(branchConfig.getConfig().getBuildMetaFormat());
                }
                if (branchConfig.getConfig().getForbidRelease() != null) {
                    result.setForbidRelease(branchConfig.getConfig().getForbidRelease());
                }
                if (branchConfig.getConfig().getUniVersion() != null) {
                    result.setUniVersion(branchConfig.getConfig().getUniVersion());
                }
                if (branchConfig.getConfig().getUniVersionRoot() != null) {
                    result.setUniVersionRoot(branchConfig.getConfig().getUniVersionRoot());
                }

                result.getExcludePaths().addAll(branchConfig.getConfig().getExcludePaths());
            }
        }

        if (result.getStrategy() == null) {
            if (strategiesByPattern.isEmpty()) {
                throw new RuntimeException("Version increment strategy not found for " + sessionConfig.getBranch() + ", " +
                        "no branch patterns in <strategy> elements defined in config. Check <strategy> elements in gitver.xml file.");
            } else {
                var joined = strategiesByPattern.entrySet().stream().map(e -> e.getKey() + " -> " + e.getValue()).collect(Collectors.joining("\n"));
                throw new RuntimeException("Version increment strategy not found for " + sessionConfig.getBranch() + ", " +
                        "non of branch patterns in <strategy> elements with specified increment strategy matched. Check <strategy> elements in gitver.xml file. " +
                        "Known strategies by branch pattern:\n" + joined);
            }
        }

        if (result.getTagMessage() == null) {
            result.setTagMessage(Objects.toString(root.getConfig().getTagMessage(), "${version}"));
        }
        if (result.getTagFormat() == null) {
            result.setTagFormat(Objects.toString(root.getConfig().getTagFormat(), "${version}"));
        }
        if (result.getVersionFormat() == null) {
            result.setVersionFormat(Objects.toString(root.getConfig().getVersionFormat(), "${version}"));
        }
        if (result.getSnapshotSuffix() == null) {
            result.setSnapshotSuffix(Objects.toString(root.getConfig().getSnapshotSuffix(), "SNAPSHOT"));
        }
        if (result.getForbidRelease() == null) {
            result.setForbidRelease(root.getConfig().getForbidRelease());
        }
        if (result.getUniVersion() == null) {
            result.setUniVersion(root.getConfig().getUniVersion());
        }
        if (result.getUniVersionRoot() == null) {
            result.setUniVersionRoot(root.getConfig().getUniVersionRoot());
        }

        result.getExcludePaths().addAll(root.getConfig().getExcludePaths());
        result.setExcludePaths(result.getExcludePaths().stream().map(Git::fixPath).distinct().toList());

        log.debug("read config {}", result);
        return result;
    }

    public static SessionConfig readSessionConfig(Properties userProperties, Properties systemProperties, Git git) {
        String branch = determineBranch(userProperties, systemProperties, git);
        if (branch == null) {
            throw new RuntimeException("Could not determine current Git branch: HEAD is detached and no supported CI reported a branch.\n" +
                    "Please ensure you are on a branch or set the branch name using -Dgitver-extension.branch=<branch-name>");
        }
        return new SessionConfig()
                .setRelease(Boolean.parseBoolean(getProperty(userProperties, systemProperties, GITVER_RELEASE_PROPERTY)))
                .setBranch(branch);
    }

    private static String determineBranch(Properties userProperties, Properties systemProperties, Git git) {
        try {
            return git.executeAndGetOutput("symbolic-ref", "--short", "HEAD");
        } catch (Exception e) {
            log.debug("most likely detached HEAD, trying to determine branch from rebase state or properties");
        }

        var rebaseBranch = determineRebaseBranch(git);
        if (StringUtils.isNotEmpty(rebaseBranch)) {
            log.debug("detached HEAD during rebase, detected branch {}", rebaseBranch);
            return stripRefsHeads(rebaseBranch);
        }

        var branch = getProperty(userProperties, systemProperties, GITVER_BRANCH_PROPERTY);
        if (StringUtils.isNotEmpty(branch)) {
            log.info("gitver: detached HEAD, branch from property property={} branch={}", GITVER_BRANCH_PROPERTY, branch);
            return stripRefsHeads(branch);
        }

        if ("false".equalsIgnoreCase(getProperty(userProperties, systemProperties, GITVER_CI_BRANCH_DETECTION_PROPERTY))) {
            log.debug("detached HEAD, CI branch detection disabled");
            return null;
        }

        var ciBranch = CiBranchDetector.detect(environment(userProperties, systemProperties), () -> remotes(git));
        if (ciBranch == null) {
            log.debug("detached HEAD, no explicit branch info given and no CI branch variables found");
            return null;
        }
        if (ciBranch.isTag()) {
            throw new RuntimeException("Could not determine current Git branch: HEAD is detached and " + ciBranch.getCi() +
                    " builds tag " + ciBranch.getName() + " (" + ciBranch.getVariable() + "), which belongs to no branch.\n" +
                    "Set the branch whose rules should apply using -Dgitver-extension.branch=<branch-name>");
        }
        log.info("gitver: detached HEAD, branch from CI ci={} variable={} branch={}",
                ciBranch.getCi(), ciBranch.getVariable(), ciBranch.getName());
        return ciBranch.getName();
    }

    /**
     * Maven кладёт переменные окружения в системные свойства с префиксом {@code env.}.
     */
    private static Map<String, String> environment(Properties userProperties, Properties systemProperties) {
        var env = new HashMap<String, String>();
        for (var props : new Properties[]{systemProperties, userProperties}) {
            for (var name : props.stringPropertyNames()) {
                if (name.startsWith("env.")) {
                    env.put(name.substring("env.".length()), props.getProperty(name));
                }
            }
        }
        return env;
    }

    private static List<String> remotes(Git git) {
        try {
            return git.executeAndGetOutput("remote").lines().map(String::trim).filter(StringUtils::isNotEmpty).toList();
        } catch (Exception e) {
            log.debug("could not list git remotes", e);
            return List.of();
        }
    }

    private static String determineRebaseBranch(Git git) {
        for (var rebaseDir : new String[]{"rebase-merge", "rebase-apply"}) {
            try {
                var headNamePath = git.executeAndGetOutput("rev-parse", "--git-path", rebaseDir + "/head-name");
                var file = new File(headNamePath);
                if (!file.isAbsolute()) {
                    file = new File(git.getRoot(), headNamePath);
                }
                if (file.isFile()) {
                    var refName = Files.readString(file.toPath()).trim();
                    if (StringUtils.isNotEmpty(refName)) {
                        return refName;
                    }
                }
            } catch (Exception e) {
                log.debug("could not read rebase head-name from {}", rebaseDir, e);
            }
        }
        return null;
    }

    private static String stripRefsHeads(String ref) {
        return ref.startsWith("refs/heads/") ? ref.substring("refs/heads/".length()) : ref;
    }

    public static String getProperty(Properties userProps, Properties sysProps, String property) {
        var res = userProps.containsKey(property) ? userProps.getProperty(property) : sysProps.getProperty(property);
        if (StringUtils.isEmpty(res) && !property.startsWith("env.")) {
            property = "env." + property.replace('.', '_').replace('-', '_').toUpperCase();
            res = userProps.containsKey(property) ? userProps.getProperty(property) : sysProps.getProperty(property);
        }
        return res;
    }
}
