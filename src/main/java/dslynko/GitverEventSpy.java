package dslynko;

import lombok.extern.slf4j.Slf4j;
import org.apache.maven.eventspy.AbstractEventSpy;
import org.apache.maven.execution.ExecutionEvent;
import org.apache.maven.execution.MavenExecutionRequest;
import org.apache.maven.project.MavenProject;
import dslynko.mojo.PreReleaseChecksMojo;
import dslynko.mojo.TagMojo;
import dslynko.utils.ConfigUtils;

import javax.inject.Inject;
import javax.inject.Named;
import javax.inject.Singleton;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Named
@Singleton
@Slf4j
public class GitverEventSpy extends AbstractEventSpy {

    private static final List<String> RELEASE_GOALS = getPossibleGoals("release");
    private static final List<String> TAG_GOALS = getPossibleGoals(TagMojo.GOAL);
    private static final List<String> PRE_RELEASE_CHECKS_GOALS = getPossibleGoals(PreReleaseChecksMojo.GOAL);

    @Inject
    private GitverModelProcessor gitverModelProcessor;

    private static List<String> getPossibleGoals(String goal) {
        return List.of(
                "gitver-extension:" + goal,
                "%s:%s".formatted(GitverExtensionInfo.projectArtifactId(), goal),
                "%s:%s:%s".formatted(GitverExtensionInfo.projectGroupId(), GitverExtensionInfo.projectArtifactId(), goal),
                "%s:%s:%s:%s".formatted(GitverExtensionInfo.projectGroupId(), GitverExtensionInfo.projectArtifactId(), GitverExtensionInfo.projectVersion(), goal)
        );
    }

    @Override
    public void onEvent(Object event) {
        switch (event) {
            case MavenExecutionRequest executionRequest -> {
                var goals = new ArrayList<String>();
                for (var goal : executionRequest.getGoals()) {
                    if (RELEASE_GOALS.contains(goal)) {
                        executionRequest.getUserProperties().setProperty(ConfigUtils.GITVER_RELEASE_PROPERTY, "true");
                        var releaseLifecycleGoal = ConfigUtils.getProperty(executionRequest, ConfigUtils.GITVER_RELEASE_LIFECYCLE_GOAL_PROPERTY);
                        goals.add(PRE_RELEASE_CHECKS_GOALS.getLast());
                        goals.add("clean");
                        goals.add(Objects.toString(releaseLifecycleGoal, "verify"));
                        goals.add(TAG_GOALS.getLast());
                    } else if (TAG_GOALS.contains(goal)) {
                        goals.add(TAG_GOALS.getLast());
                    } else if (PRE_RELEASE_CHECKS_GOALS.contains(goal)) {
                        goals.add(PRE_RELEASE_CHECKS_GOALS.getLast());
                    } else {
                        goals.add(goal);
                    }
                }
                executionRequest.setGoals(goals);
            }
            case ExecutionEvent executionEvent when executionEvent.getType() == ExecutionEvent.Type.ProjectStarted -> {
                var project = executionEvent.getProject();
                var managedModule = gitverModelProcessor.getManagedModule(project.getModel());
                if (managedModule != null) {
                    project.setFile(managedModule.getGitverPomFile());
                    project.getModel().setPomFile(managedModule.getGitverPomFile());
                    project.getOriginalModel().setPomFile(managedModule.getGitverPomFile());
                }
                shareContext(project, managedModule);
            }
            default -> {
            }
        }
    }

    /**
     * Mojo плагина загружены другим classloader и объекты расширения им недоступны, поэтому
     * всё нужное кладётся в контекст проекта значениями типов JDK - см. {@link GitverContext}.
     * <p>
     * {@link GitverContext#TAGGABLE} и {@link GitverContext#RELEASE_FORBIDDEN} выставляются и для
     * неуправляемых модулей: первое - чтобы mojo отличал "этот модуль не тегируется" от "расширение
     * вообще не отработало", второе - потому что запрет релиза относится к ветке, а не к модулю.
     */
    private void shareContext(MavenProject project, GitverVersionedModuleInfo managedModule) {
        var model = project.getModel();
        var releaseForbidden = gitverModelProcessor.isReleaseForbidden();
        if (releaseForbidden != null) {
            project.setContextValue(GitverContext.RELEASE_FORBIDDEN, releaseForbidden);
        }

        project.setContextValue(GitverContext.TAGGABLE, gitverModelProcessor.isTaggable(model));
        if (managedModule == null) {
            return;
        }

        var lastCommit = managedModule.getLastCommit();
        var commitHash = lastCommit == null ? null : lastCommit.getHash();
        project.setContextValue(GitverContext.TAG_COMMIT, Objects.toString(commitHash, ""));
        project.setContextValue(GitverContext.TAG_NAME, gitverModelProcessor.getTagName(model));
        project.setContextValue(GitverContext.TAG_MESSAGE, gitverModelProcessor.getTagMessage(model));
    }
}
