package dslynko;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.maven.AbstractMavenLifecycleParticipant;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Model;
import dslynko.config.Config;
import dslynko.config.SessionConfig;
import dslynko.utils.ConfigUtils;
import dslynko.utils.Git;
import dslynko.utils.GroupArtifactVersion;
import dslynko.utils.Interpolation;
import dslynko.utils.PomUtils;
import dslynko.utils.SessionProperties;

import javax.inject.Named;
import javax.inject.Singleton;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Named
@Singleton
@Slf4j
public final class GitverVersioning extends AbstractMavenLifecycleParticipant {

    public static final String GITVER_POM_FILENAME = ".gitver-pom.xml";

    private MavenSession session;

    /**
     * Запущена цель {@code gitver-extension:release}. Выставляет {@link GitverEventSpy} до чтения pom.
     */
    private volatile boolean releaseGoal;

    private File projectRoot;
    private Config config;
    private Git git;
    private SessionConfig sessionConfig;
    private GitverMavenModulesTraverser modulesTraverser;

    private Map<String, GitverVersionedModuleInfo> managedModules;
    private GitverModule uniVersionRoot;

    /**
     * Под Maven процессор живёт одну сборку, а под m2e (Eclipse, jdtls) - пока жив IDE, и
     * {@code afterSessionStart} не вызывается. Поэтому модель сверяется с содержимым pom: иначе
     * после правки pom IDE до перезапуска получала бы модель, прочитанную при старте.
     */
    private final Map<File, CachedModel> sessionModelCache = new ConcurrentHashMap<>();

    /**
     * pom внутри проекта, которые не связаны с его модулями (например проекты интеграционных тестов). Запоминаются,
     * чтобы {@link #rescanModules} не обходил на них дерево модулей при каждом чтении.
     */
    private final Set<File> unrelatedPoms = ConcurrentHashMap.newKeySet();

    /**
     * Состояние git, по которому посчитаны версии: HEAD, ветка и теги. Под m2e процессор переживает checkout, rebase
     * и появление новых тегов, а pom при этом не меняются. Без сверки IDE до перезапуска получала бы версии,
     * посчитанные при старте, и зависимости между модулями уходили бы на чужие версии.
     */
    private String gitState;

    /** Время изменения и размер файлов git, которые меняются вместе с HEAD и тегами: дешёвая сверка без запуска git. */
    private String gitFilesStamp;
    private List<File> gitStampFiles;

    public void setReleaseGoal(boolean releaseGoal) {
        this.releaseGoal = releaseGoal;
    }

    public boolean isReleaseGoal() {
        return releaseGoal;
    }

    @Override
    public void afterSessionStart(MavenSession session) {
        this.session = session;
    }

    public Model processModel(Model model) throws IOException {
        readConfig(model);
        if (resetOnGitStateChange()) {
            readConfig(model);
        }

        if (!modulesTraverser.isRelatedPom(model.getPomFile())) {
            return model;
        }

        var relativePath = Git.fixPath(git.getRoot().toPath().relativize(model.getProjectDirectory().toPath()).toString());
        if (config.getExcludePaths().stream().anyMatch(excluded -> Git.isInside(relativePath, excluded))) {
            log.info("{}: skipped - excluded path", GroupArtifactVersion.of(model).getShort());
            if (managedModules == null) {
                log.info("build started on excluded module - ignoring entire project");
                managedModules = Map.of();
            }
            return model;
        }

        init(model);

        var projectGAV = GroupArtifactVersion.of(model);
        if (projectGAV.getVersion() == null) {
            log.trace("skip model - can not determine project version - {}", model.getPomFile());
            return model;
        }

        if (!managedModules.containsKey(projectGAV.getShort()) && !rescanModules(model, projectGAV)) {
            if (log.isTraceEnabled()) {
                log.trace("skip model - unrelated project - {}", model.getPomFile());
            }
            return model;
        }

        var originalPomFile = model.getPomFile().getCanonicalFile();
        var pomContent = Files.readAllBytes(originalPomFile.toPath());
        return sessionModelCache.compute(originalPomFile, (key, cached) -> {
            if (cached != null && Arrays.equals(cached.getPomContent(), pomContent)) {
                return cached;
            }
            if (cached != null) {
                // Правка pom могла подключить модулем один из уже отвергнутых
                unrelatedPoms.clear();
            }
            addProjectProperties(model);
            updateParentVersion(model, projectGAV);
            updateProjectVersion(model, projectGAV);

            var gitverPom = PomUtils.writePom(model, GITVER_POM_FILENAME);
            model.setPomFile(gitverPom);

            return new CachedModel(pomContent, model);
        }).getModel();
    }

    private void readConfig(Model model) {
        if (projectRoot == null) {
            log.info("gitver: reading config");
            projectRoot = ConfigUtils.findProjectRoot(model.getPomFile());
            git = new Git(model.getPomFile());
            sessionConfig = ConfigUtils.readSessionConfig(
                SessionProperties.getUserProperties(session), SessionProperties.getSystemProperties(session), git);
            if (releaseGoal) {
                sessionConfig.setRelease(true);
            }
            config = ConfigUtils.readXmlConfig(sessionConfig, projectRoot);
            modulesTraverser = new GitverMavenModulesTraverser(projectRoot, git, config);
        }
    }

    /**
     * Под Maven процессор живёт одну сборку, и git за это время не меняется - сверка нужна только без сессии (m2e).
     *
     * @return true, если состояние git изменилось и всё посчитанное сброшено
     */
    private synchronized boolean resetOnGitStateChange() {
        if (session != null) {
            return false;
        }
        var stamp = gitFilesStamp();
        if (stamp != null && stamp.equals(gitFilesStamp)) {
            return false;
        }
        gitFilesStamp = stamp;
        var state = git.executeAndGetOutput("rev-parse", "HEAD", "--symbolic-full-name", "HEAD")
                + "\n" + git.executeAndGetOutput("for-each-ref", "--format=%(objectname) %(refname)", "refs/tags");
        if (gitState == null || gitState.equals(state)) {
            gitState = state;
            return false;
        }
        log.info("gitver: git HEAD or tags changed, recalculating versions");
        gitState = state;
        projectRoot = null;
        gitStampFiles = null;
        managedModules = null;
        uniVersionRoot = null;
        sessionModelCache.clear();
        unrelatedPoms.clear();
        return true;
    }

    /**
     * logs/HEAD дописывается при каждом движении HEAD (checkout, commit, rebase, reset), новые теги ложатся в
     * refs/tags или packed-refs. Для worktree HEAD и его журнал свои, а refs общие.
     *
     * @return отпечаток или null, если файлы git найти не удалось - тогда сверка идёт через git каждый раз
     */
    private String gitFilesStamp() {
        if (gitStampFiles == null) {
            try {
                var dirs = git.executeAndGetOutput("rev-parse", "--absolute-git-dir", "--git-common-dir").split("\n");
                var gitDir = new File(dirs[0]);
                var commonDir = new File(dirs[1]).isAbsolute() ? new File(dirs[1]) : new File(git.getRoot(), dirs[1]);
                gitStampFiles = List.of(new File(gitDir, "HEAD"), new File(gitDir, "logs/HEAD"),
                        new File(commonDir, "packed-refs"), new File(commonDir, "refs/tags"));
            } catch (RuntimeException e) {
                log.debug("could not locate git directory", e);
                gitStampFiles = List.of();
            }
        }
        if (gitStampFiles.isEmpty()) {
            return null;
        }
        var sb = new StringBuilder();
        for (var file : gitStampFiles) {
            sb.append(file.lastModified()).append(':').append(file.length()).append(';');
        }
        return sb.toString();
    }

    private synchronized void init(Model model) {
        if (managedModules == null) {
            calculateModules(model);
        }
    }

    private void calculateModules(Model model) {
        log.info("gitver: reading modules and calculating versions");
        var modules = modulesTraverser.describeModules(model);
        if (Boolean.TRUE.equals(config.getUniVersion())) {
            var rootId = config.getUniVersionRoot();
            if (rootId == null || rootId.isEmpty()) {
                rootId = GroupArtifactVersion.of(PomUtils.readModel(new File(projectRoot, "pom.xml"))).getShort();
            }
            uniVersionRoot = modules.get(rootId);
            if (uniVersionRoot == null) {
                throw new IllegalStateException("Unified version root is not managed by Gitver: " + rootId);
            }
            managedModules = new GitverUniModuleVersionProcessor(git, config, sessionConfig, modules, uniVersionRoot)
                    .processModules();
        } else {
            uniVersionRoot = null;
            managedModules = new GitverSeparateModuleVersionProcessor(git, config, sessionConfig, modules)
                    .processModules();
        }
    }

    /**
     * Модуль, которого нет среди посчитанных, под m2e может оказаться добавленным после старта IDE: состав модулей
     * считается один раз, а процессор живёт, пока жив IDE. Если от pom по родителям и модулям доходит до корневого pom
     * проекта, состав и версии пересчитываются заново. Иначе pom запоминается как посторонний, чтобы не обходить дерево
     * модулей на каждом чтении.
     * <p>
     * Связь проверяется по файлу корневого pom, а не по GAV: копия проекта внутри него (git worktree) имеет те же GAV,
     * но свой корень.
     */
    private synchronized boolean rescanModules(Model model, GroupArtifactVersion projectGAV) throws IOException {
        if (managedModules.containsKey(projectGAV.getShort())) {
            return true;
        }
        var pomFile = model.getPomFile().getCanonicalFile();
        if (managedModules.isEmpty() || unrelatedPoms.contains(pomFile)) {
            return false;
        }
        var rootPom = new File(projectRoot, "pom.xml").getCanonicalFile();
        var connectedToRoot = false;
        for (var module : modulesTraverser.traverseModules(model).values()) {
            if (module.getPomFile().getCanonicalFile().equals(rootPom)) {
                connectedToRoot = true;
                break;
            }
        }
        if (connectedToRoot) {
            log.info("gitver: new module found, recalculating versions module={}", projectGAV.getShort());
            calculateModules(model);
            // Закешированные модели несут старый набор свойств gitver.<artifactId>.version и путь к прежнему .gitver-pom.xml
            sessionModelCache.clear();
            unrelatedPoms.clear();
        }
        if (managedModules.containsKey(projectGAV.getShort())) {
            return true;
        }
        unrelatedPoms.add(pomFile);
        return false;
    }

    private void addProjectProperties(Model projectModel) {
        managedModules.forEach((gav, module) -> {
            var split = gav.split(":");
            var propertyName = "gitver." + split[1] + ".version";
            if (!projectModel.getProperties().containsKey(propertyName)) {
                var version = module.getCurrentVersionString(config.getVersionFormat());
                projectModel.getProperties().setProperty(propertyName, version);
            }
        });

        var self = managedModules.get(GroupArtifactVersion.of(projectModel).getShort());
        projectModel.getProperties().putAll(self.getCurrentVersionPlaceholders());
    }

    private void updateProjectVersion(Model projectModel, GroupArtifactVersion projectGAV) {
        if (managedModules.containsKey(projectGAV.getShort())) {
            var module = managedModules.get(projectGAV.getShort());
            var version = module.getCurrentVersionString(config.getVersionFormat());
            log.info("{}: set version to {}", projectGAV.getShort(), version);
            projectModel.setVersion(version);
        }
    }

    private void updateParentVersion(Model projectModel, GroupArtifactVersion projectGAV) {
        var parent = projectModel.getParent();
        if (parent != null) {
            var parentGAV = GroupArtifactVersion.of(parent);
            if (managedModules.containsKey(parentGAV.getShort())) {
                var module = managedModules.get(parentGAV.getShort());
                var version = module.getCurrentVersionString(config.getVersionFormat());
                log.info("{}: set parent version to {} ({})", projectGAV.getShort(), version, parentGAV.getShort());
                parent.setVersion(version);
            }
        }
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
     * только корневой модуль. В остальных случаях тегируется каждый управляемый расширением модуль.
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
     */
    public String getTagName(Model model) {
        var module = getManagedModule(model);
        if (module == null) {
            return null;
        }
        return Interpolation.interpolate(config.getTagFormat(), getTagPlaceholders(model, module));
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
        var placeholders = module.getCurrentVersionPlaceholders();
        placeholders.put("artifactId", model.getArtifactId());
        placeholders.put("project.artifactId", model.getArtifactId());
        placeholders.put("groupId", model.getGroupId());
        placeholders.put("project.groupId", model.getGroupId());
        return placeholders;
    }

    public GitverVersionedModuleInfo getManagedModule(Model model) {
        if (managedModules == null) {
            return null;
        }
        return managedModules.get(GroupArtifactVersion.of(model).getShort());
    }

    @RequiredArgsConstructor
    @Getter
    private static class CachedModel {
        private final byte[] pomContent;
        private final Model model;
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
