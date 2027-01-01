package dslynko.mojo;

import lombok.extern.slf4j.Slf4j;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import dslynko.GitverContext;
import dslynko.GitverRelease;
import dslynko.utils.GroupArtifactVersion;

/**
 * {@link dslynko.GitverVersioning} содержит все необходимые данные - вычисленные версии,
 * конфиги - но заинжектить его сюда нельзя: mojo живёт в другом realm и получил бы пустой инстанс.
 * Поэтому имя тега, сообщение и коммит расширение кладёт в контекст проекта - см. {@link GitverContext}.
 * <p>
 * Maven выполняет все цели для одного проекта, прежде чем перейти к следующему. Поэтому теги ставятся,
 * когда цель дошла до каждого проекта реактора: иначе тег корневого модуля ушёл бы в origin до сборки
 * остальных модулей и до выгрузки, которую плагины вроде central-publishing делают на последнем модуле.
 */
@Slf4j
@Mojo(name = TagMojo.GOAL, threadSafe = true)
public class TagMojo extends AbstractMojo {

    public static final String GOAL = "tag";

    /**
     * Цель дошла до проекта. Отметка живёт в контексте проекта, а не в поле mojo: на каждый проект свой экземпляр.
     */
    private static final String REACHED = "gitver.tag.reached";

    @Parameter(defaultValue = "${project}", required = true, readonly = true)
    private MavenProject project;

    @Parameter(defaultValue = "${session}", required = true, readonly = true)
    private MavenSession session;

    @Override
    public void execute() throws MojoExecutionException {
        // Ошибку в контексте проекта видно сразу, а не после сборки всего реактора
        var ownTag = readTag(project);
        if (ownTag == null) {
            log.info("Skipping {} as not tagged in current gitver-extension configuration",
                    GroupArtifactVersion.of(project.getModel()).getShort());
        }
        synchronized (TagMojo.class) {
            project.setContextValue(REACHED, Boolean.TRUE);
            var pending = session.getProjects().stream()
                    .filter(reactorProject -> reactorProject.getContextValue(REACHED) == null)
                    .count();
            if (pending > 0) {
                if (ownTag != null) {
                    log.info("Deferring tag until the whole reactor is built tag={} pendingProjects={}", ownTag.name, pending);
                }
                return;
            }
            for (var reactorProject : session.getProjects()) {
                var tag = readTag(reactorProject);
                if (tag == null) {
                    continue;
                }
                try {
                    GitverRelease.tag(reactorProject.getBasedir(), tag.moduleId, tag.name, tag.message, tag.commit);
                } catch (RuntimeException e) {
                    throw new MojoExecutionException(e.getMessage(), e);
                }
            }
        }
    }

    /**
     * @return {@code null}, если модуль не тегируется
     */
    private Tag readTag(MavenProject reactorProject) throws MojoExecutionException {
        var moduleId = GroupArtifactVersion.of(reactorProject.getModel()).getShort();
        var taggable = (Boolean) reactorProject.getContextValue(GitverContext.TAGGABLE);
        if (taggable == null) {
            throw new MojoExecutionException("Missing Gitver context for " + moduleId);
        }
        if (!taggable) {
            return null;
        }
        var tag = new Tag();
        tag.moduleId = moduleId;
        tag.name = (String) reactorProject.getContextValue(GitverContext.TAG_NAME);
        if (tag.name == null) {
            throw new MojoExecutionException("Version " + reactorProject.getVersion() + " of " + moduleId
                    + " does not fit <tagFormat>, unable to tag");
        }
        tag.message = (String) reactorProject.getContextValue(GitverContext.TAG_MESSAGE);
        tag.commit = (String) reactorProject.getContextValue(GitverContext.TAG_COMMIT);
        return tag;
    }

    private static class Tag {
        private String moduleId;
        private String name;
        private String message;
        private String commit;
    }
}
