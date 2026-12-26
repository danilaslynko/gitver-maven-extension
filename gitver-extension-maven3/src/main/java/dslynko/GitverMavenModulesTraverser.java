package dslynko;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.maven.model.Model;
import dslynko.config.Config;
import dslynko.utils.Git;
import dslynko.utils.GroupArtifactVersion;
import dslynko.utils.PomUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

@Slf4j
@RequiredArgsConstructor
public class GitverMavenModulesTraverser {

    private final File projectRoot;
    private final Git git;
    private final Config config;

    public Map<String, Model> traverseModules(Model projectModel) {
        var modules = new HashMap<String, Model>();
        traverseModules(projectModel, modules);
        return modules;
    }

    private void traverseModules(Model projectModel, Map<String, Model> modules) {
        var groupAndArtifact = GroupArtifactVersion.of(projectModel).getShort();
        if (modules.containsKey(groupAndArtifact)) {
            return;
        }

        var relativePath = git.getRoot().toPath().relativize(projectModel.getProjectDirectory().toPath()).toString();
        if (config.getExcludePaths().stream().anyMatch(relativePath::startsWith)) {
            return;
        }

        log.debug("{}: found", groupAndArtifact);
        modules.put(groupAndArtifact, projectModel);

        if (projectModel.getParent() != null) {
            var parentGAV = GroupArtifactVersion.of(projectModel.getParent());
            var parentProjectPomFile = getParentProjectPomFile(projectModel);
            if (isRelatedPom(parentProjectPomFile)) {
                var parentProjectModel = PomUtils.readModel(parentProjectPomFile);
                var parentProjectGAV = GroupArtifactVersion.of(parentProjectModel);
                if (parentProjectGAV.equals(parentGAV)) {
                    traverseModules(parentProjectModel, modules);
                }
            }
        }

        var parentProjectModel = searchParentProjectInParentDirectory(projectModel);
        if (parentProjectModel != null) {
            traverseModules(parentProjectModel, modules);
        }

        for (var modulePomFile : PomUtils.getProjectModules(projectModel)) {
            var moduleProjectModel = PomUtils.readModel(modulePomFile);
            traverseModules(moduleProjectModel, modules);
        }
    }

    public Map<String, GitverModule> describeModules(Model projectModel) {
        var modules = new HashMap<String, GitverModule>();
        traverseModules(projectModel).forEach((id, model) -> {
            var gav = GroupArtifactVersion.of(model);
            var excluded = new ArrayList<>(config.getExcludePaths());
            for (var child : PomUtils.getProjectModules(model)) {
                excluded.add(relativePath(child.getParentFile()));
            }

            var dependencies = new ArrayList<String>();
            if (model.getParent() != null) {
                dependencies.add(GroupArtifactVersion.of(model.getParent()).getShort());
            }
            model.getDependencies().forEach(dep -> dependencies.add(GroupArtifactVersion.of(dep).getShort()));
            model.getProfiles().forEach(profile -> profile.getDependencies()
                    .forEach(dep -> dependencies.add(GroupArtifactVersion.of(dep).getShort())));

            modules.put(id, new GitverModule(gav.getGroupId(), gav.getArtifactId(),
                    relativePath(model.getProjectDirectory()), excluded, dependencies));
        });
        return modules;
    }

    private String relativePath(File directory) {
        return Git.fixPath(git.getRoot().toPath().relativize(directory.toPath()).toString());
    }

    public boolean isRelatedPom(File pomFile) {
        return pomFile != null &&
                pomFile.exists() &&
                pomFile.isFile() &&
                pomFile.getName().endsWith(".xml") &&
                pomFile.getAbsolutePath().startsWith(projectRoot.getAbsolutePath() + File.separator) &&
                pomFile.getAbsolutePath().startsWith(git.getRoot().getAbsolutePath() + File.separator);
    }

    private Model searchParentProjectInParentDirectory(Model projectModel) {
        var parentDirectoryPomFile = new File(projectModel.getProjectDirectory().getParentFile(), "pom.xml");
        if (parentDirectoryPomFile.exists() && isRelatedPom(parentDirectoryPomFile)) {
            var parentDirectoryProjectModel = PomUtils.readModel(parentDirectoryPomFile);
            for (var modulePomFile : PomUtils.getProjectModules(parentDirectoryProjectModel)) {
                if (modulePomFile.getAbsolutePath().equals(projectModel.getPomFile().getAbsolutePath())) {
                    return parentDirectoryProjectModel;
                }
            }
        }
        return null;
    }

    private File getParentProjectPomFile(Model projectModel) {
        if (projectModel.getParent() == null) {
            return null;
        }

        // Maven 4 leaves an omitted relativePath null. An explicit empty path disables local lookup.
        var relativePath = projectModel.getParent().getRelativePath();
        if ("".equals(relativePath)) {
            return null;
        }
        var parentProjectPomFile = PomUtils.findPom(projectModel.getProjectDirectory(),
                relativePath == null ? "../pom.xml" : relativePath);
        if (parentProjectPomFile.exists()) {
            return parentProjectPomFile;
        }

        return null;
    }
}
