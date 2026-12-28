package dslynko;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Model;
import dslynko.config.Config;
import dslynko.utils.Git;
import dslynko.utils.GroupArtifactVersion;
import dslynko.utils.Interpolation;
import dslynko.utils.PomUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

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

        var relativePath = relativePath(projectModel.getProjectDirectory());
        if (config.getExcludePaths().stream().anyMatch(excluded -> Git.isInside(relativePath, excluded))) {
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
        var models = traverseModules(projectModel);
        var parents = models.values().stream()
                .map(Model::getParent)
                .filter(Objects::nonNull)
                .map(parent -> GroupArtifactVersion.of(parent).getShort())
                .collect(Collectors.toSet());
        models.forEach((id, model) -> {
            var gav = GroupArtifactVersion.of(model);
            var excluded = new ArrayList<>(config.getExcludePaths());
            for (var child : PomUtils.getProjectModules(model)) {
                excluded.add(relativePath(child.getParentFile()));
            }

            var properties = getCoordinateProperties(model, models);
            var dependencies = new ArrayList<String>();
            if (model.getParent() != null) {
                dependencies.add(GroupArtifactVersion.of(model.getParent()).getShort());
            }
            model.getDependencies().forEach(dep -> dependencies.add(getDependencyId(dep, properties)));
            model.getProfiles().forEach(profile -> profile.getDependencies()
                    .forEach(dep -> dependencies.add(getDependencyId(dep, properties))));
            if (isBom(model) && !parents.contains(id)) {
                getManagedDependencies(model)
                        .forEach(dep -> dependencies.add(getDependencyId(dep, properties)));
            }

            modules.put(id, new GitverModule(gav.getGroupId(), gav.getArtifactId(),
                    relativePath(model.getProjectDirectory()), excluded, dependencies));
        });
        return modules;
    }

    private static String getDependencyId(Dependency dependency, Map<String, Object> properties) {
        return Interpolation.interpolate(GroupArtifactVersion.of(dependency).getShort(), properties);
    }

    /**
     * Свойства, через которые обычно задают координаты зависимостей. Модель здесь ещё не обработана Maven,
     * поэтому наследование от локальных родителей собирается вручную.
     */
    private static Map<String, Object> getCoordinateProperties(Model model, Map<String, Model> models) {
        var gav = GroupArtifactVersion.of(model);
        var properties = new HashMap<String, Object>();
        properties.put("project.groupId", gav.getGroupId());
        properties.put("project.artifactId", gav.getArtifactId());
        if (model.getParent() != null) {
            properties.put("project.parent.groupId", model.getParent().getGroupId());
            properties.put("project.parent.artifactId", model.getParent().getArtifactId());
        }

        var visited = new HashSet<String>();
        var current = model;
        while (current != null && visited.add(GroupArtifactVersion.of(current).getShort())) {
            current.getProperties().forEach((name, value) -> properties.putIfAbsent(name.toString(), value));
            var parent = current.getParent();
            current = parent == null ? null : models.get(GroupArtifactVersion.of(parent).getShort());
        }
        return properties;
    }

    /**
     * BOM публикует версии модулей, поэтому меняется вместе с ними. Родителя так учитывать нельзя: модули сами
     * зависят от него, и получился бы цикл.
     */
    private static boolean isBom(Model model) {
        return "pom".equals(model.getPackaging()) || "bom".equals(model.getPackaging());
    }

    private static List<Dependency> getManagedDependencies(Model model) {
        var dependencies = new ArrayList<Dependency>();
        if (model.getDependencyManagement() != null) {
            dependencies.addAll(model.getDependencyManagement().getDependencies());
        }
        for (var profile : model.getProfiles()) {
            if (profile.getDependencyManagement() != null) {
                dependencies.addAll(profile.getDependencyManagement().getDependencies());
            }
        }
        return dependencies;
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
