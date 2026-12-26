package dslynko.mojo;

import lombok.extern.slf4j.Slf4j;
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
 */
@Slf4j
@Mojo(name = TagMojo.GOAL, threadSafe = true)
public class TagMojo extends AbstractMojo {

    public static final String GOAL = "tag";

    @Parameter(defaultValue = "${project}", required = true, readonly = true)
    private MavenProject project;

    @Override
    public synchronized void execute() throws MojoExecutionException {
        var moduleId = GroupArtifactVersion.of(project.getModel()).getShort();
        var taggable = (Boolean) project.getContextValue(GitverContext.TAGGABLE);
        if (taggable == null) {
            throw new MojoExecutionException("Missing Gitver context for " + moduleId);
        }
        if (!taggable) {
            log.info("Skipping {} as not tagged in current gitver-extension configuration", moduleId);
            return;
        }
        var tagName = (String) project.getContextValue(GitverContext.TAG_NAME);
        if (tagName == null) {
            throw new MojoExecutionException("Version " + project.getVersion() + " of " + moduleId
                    + " does not fit <tagFormat>, unable to tag");
        }
        try {
            GitverRelease.tag(project.getBasedir(), moduleId,
                    tagName,
                    (String) project.getContextValue(GitverContext.TAG_MESSAGE),
                    (String) project.getContextValue(GitverContext.TAG_COMMIT));
        } catch (RuntimeException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        }
    }
}
