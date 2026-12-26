package dslynko;

import lombok.Data;
import lombok.experimental.Accessors;
import org.apache.maven.model.Model;
import dslynko.config.Config;
import dslynko.utils.ConfigUtils;
import dslynko.utils.Git;
import dslynko.utils.GitLogEntry;
import dslynko.utils.GroupArtifactVersion;
import dslynko.utils.PomUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

@Data
@Accessors(chain = true)
public class GitverMavenModuleInfo {

    private final Model model;
    private final GroupArtifactVersion gav;
    private final String gitRootRelativePath;
    private final List<String> excludedPaths;

    private GitLogEntry lastCommit = GitLogEntry.EMPTY;

    public GitverMavenModuleInfo(Config config, Git git, Model model) {
        this.model = model;
        this.gav = GroupArtifactVersion.of(model);
        this.gitRootRelativePath = getGitRootRelativePath(git, model.getProjectDirectory());
        this.excludedPaths = getModuleExcludedPaths(config, git, model);
    }

    public String getGroupAndArtifact() {
        return gav.getShort();
    }

    private static List<String> getModuleExcludedPaths(Config config, Git git, Model model) {
        var excludedPaths = new ArrayList<>(config.getExcludePaths());
        for (var module : PomUtils.getProjectModules(model)) {
            excludedPaths.add(getGitRootRelativePath(git, module.getParentFile()));
        }
        return excludedPaths;
    }

    private static String getGitRootRelativePath(Git git, File file) {
        return ConfigUtils.fixPath(git.getRoot().toPath().toAbsolutePath().relativize(file.toPath().toAbsolutePath()).toString());
    }
}
