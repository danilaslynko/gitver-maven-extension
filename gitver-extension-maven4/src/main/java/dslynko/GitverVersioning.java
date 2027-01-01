package dslynko;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.maven.AbstractMavenLifecycleParticipant;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Model;
import dslynko.config.Config;
import dslynko.utils.ConfigUtils;
import dslynko.utils.Git;
import dslynko.utils.GroupArtifactVersion;
import dslynko.utils.Interpolation;
import dslynko.utils.PomUtils;
import dslynko.utils.SessionProperties;

import javax.inject.Named;
import javax.inject.Singleton;
import java.io.File;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

@Named
@Singleton
@Slf4j
public final class GitverVersioning extends AbstractMavenLifecycleParticipant {
    private MavenSession session;

    /**
     * Запущена цель {@code gitver-extension:release}. Выставляет {@link GitverEventSpy} до чтения pom.
     */
    private volatile boolean releaseGoal;

    private Config config;
    private GitverModule uniVersionRoot;
    private Map<String, GitverVersionedModuleInfo> managedModules = Map.of();
    private Map<String, String> declaredVersions = Map.of();
    private Map<Path, String> versionsByPom = Map.of();

    public void setReleaseGoal(boolean releaseGoal) {
        this.releaseGoal = releaseGoal;
    }

    public boolean isReleaseGoal() {
        return releaseGoal;
    }

    @Override
    public void afterSessionStart(MavenSession session) {
        this.session = session;
        config = null;
        uniVersionRoot = null;
        managedModules = Map.of();
        declaredVersions = Map.of();
        versionsByPom = Map.of();
        var pom = session.getRequest().getPom();
        if (pom == null || !pom.isFile()) {
            return;
        }
        var projectRoot = ConfigUtils.findProjectRoot(pom);
        if (!new File(projectRoot, ".mvn/gitver.xml").isFile()) {
            return;
        }
        var git = new Git(pom);
        var sessionConfig = ConfigUtils.readSessionConfig(
                SessionProperties.getUserProperties(session), SessionProperties.getSystemProperties(session), git);
        if (releaseGoal) {
            sessionConfig.setRelease(true);
        }
        config = ConfigUtils.readXmlConfig(sessionConfig, projectRoot);
        var modulesTraverser = new GitverMavenModulesTraverser(projectRoot, git, config);
        var rootPom = new File(projectRoot, "pom.xml");
        var root = PomUtils.readModel(rootPom.isFile() ? rootPom : pom);
        var projectId = GroupArtifactVersion.of(root).getShort();
        var models = modulesTraverser.traverseModules(root);
        if (models.values().stream().noneMatch(model -> isSamePom(model.getPomFile(), pom))) {
            // Запущен проект, который не входит в корневой реактор
            modulesTraverser.traverseModules(PomUtils.readModel(pom)).forEach(models::putIfAbsent);
        }
        var modules = modulesTraverser.describeModules(models);
        if (modules.isEmpty()) {
            return;
        }
        Map<String, GitverVersionedModuleInfo> calculated;
        if (Boolean.TRUE.equals(config.getUniVersion())) {
            var rootId = config.getUniVersionRoot();
            if (rootId == null || rootId.isEmpty()) {
                rootId = projectId;
            }
            uniVersionRoot = modules.get(rootId);
            if (uniVersionRoot == null) {
                throw new IllegalStateException("Unified version root is not managed by Gitver: " + rootId);
            }
            calculated = new GitverUniModuleVersionProcessor(git, config, sessionConfig, modules, uniVersionRoot)
                    .processModules();
        } else {
            calculated = new GitverSeparateModuleVersionProcessor(git, config, sessionConfig, modules)
                    .processModules();
        }

        var declared = new HashMap<String, String>();
        models.forEach((id, model) -> {
            var version = modulesTraverser.findDeclaredVersion(model, models);
            if (version != null) {
                declared.put(id, version);
            }
        });
        GitverProperties.publish(session.getUserProperties(), calculated, declared, projectId, config.getVersionFormat());

        // Only a module without a declared or locally inherited version gets the calculated one.
        var generated = new HashMap<Path, String>();
        models.forEach((id, model) -> {
            if (!declared.containsKey(id)) {
                var version = calculated.get(id).getCurrentVersionString(config.getVersionFormat());
                generated.put(model.getPomFile().toPath().toAbsolutePath().normalize(), version);
                log.info("{}: set version to {}", id, version);
            }
        });
        versionsByPom = Map.copyOf(generated);
        declaredVersions = Map.copyOf(declared);
        managedModules = Map.copyOf(calculated);
    }

    private static boolean isSamePom(File first, File second) {
        return first.toPath().toAbsolutePath().normalize().equals(second.toPath().toAbsolutePath().normalize());
    }

    public String versionFor(Path pom) {
        return versionsByPom.get(pom.toAbsolutePath().normalize());
    }

    /**
     * Запрещён ли релиз на текущей ветке. Свойство ветки, а не модуля, поэтому одинаково для всех
     * проектов реактора. {@code null}, если конфиг ещё не прочитан - вызывающий не должен трактовать
     * это как разрешение.
     */
    public Boolean isReleaseForbidden() {
        if (config == null) {
            return null;
        }
        return Boolean.TRUE.equals(config.getForbidRelease());
    }

    /**
     * В конфигурации {@code <uniVersion>} тег вешается один на весь проект, поэтому тегируется
     * только корневой модуль. В остальных случаях тегируется каждый модуль, в том числе с версией, указанной в pom.
     */
    public boolean isTaggable(Model model) {
        if (getManagedModule(model) == null) {
            return false;
        }
        if (uniVersionRoot == null) {
            return true;
        }
        return uniVersionRoot.id().equals(GroupArtifactVersion.of(model).getShort());
    }

    /**
     * Имя тега модуля. Считается здесь, а не в mojo, потому что здесь ещё жива вычисленная версия -
     * mojo пришлось бы разбирать её обратно из строки по {@code versionFormat}, теряя всё,
     * что этот формат не выводит.
     *
     * @return {@code null}, если модуль неизвестен или его версию нельзя подставить в {@code tagFormat}
     */
    public String getTagName(Model model) {
        var module = getManagedModule(model);
        if (module == null) {
            return null;
        }
        var tagName = Interpolation.interpolate(config.getTagFormat(), getTagPlaceholders(model, module));
        return tagName.contains("${") ? null : tagName;
    }

    public String getTagMessage(Model model) {
        var module = getManagedModule(model);
        if (module == null) {
            return null;
        }
        return Interpolation.interpolate(config.getTagMessage(), getTagPlaceholders(model, module),
                model, new ModelWrapper(model), SessionProperties.getSystemProperties(session), SessionProperties.getUserProperties(session));
    }

    private Map<String, Object> getTagPlaceholders(Model model, GitverVersionedModuleInfo module) {
        var placeholders = getTagVersionPlaceholders(model, module);
        placeholders.put("artifactId", model.getArtifactId());
        placeholders.put("project.artifactId", model.getArtifactId());
        placeholders.put("groupId", model.getGroupId());
        placeholders.put("project.groupId", model.getGroupId());
        return placeholders;
    }

    /**
     * В тег идёт версия, с которой модуль собран. Если она пришла из вычисленной, в том числе через
     * {@code ${gitver.version}}, берётся вычисленная: {@code versionFormat} мог вывести её не целиком.
     */
    private Map<String, Object> getTagVersionPlaceholders(Model model, GitverVersionedModuleInfo module) {
        var declared = declaredVersions.get(module.getModule().id());
        var literal = declared != null && !GitverProperties.isExpression(declared);
        if (!literal && module.getCurrentVersionString(config.getVersionFormat()).equals(model.getVersion())) {
            return module.getCurrentVersionPlaceholders();
        }
        return GitverVersionedModuleInfo.getVersionPlaceholders(model.getVersion());
    }

    public GitverVersionedModuleInfo getManagedModule(Model model) {
        if (managedModules == null) {
            return null;
        }
        return managedModules.get(GroupArtifactVersion.of(model).getShort());
    }

    /**
     * Открывает модель под именем {@code project}, чтобы в {@code <tagMessage>} работали
     * плейсхолдеры вида {@code ${project.name}}.
     */
    @RequiredArgsConstructor
    @Getter
    public static class ModelWrapper {
        private final Model project;
    }
}
