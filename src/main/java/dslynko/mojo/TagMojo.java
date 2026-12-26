package dslynko.mojo;

import lombok.extern.slf4j.Slf4j;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import dslynko.GitverContext;
import dslynko.utils.Git;
import dslynko.utils.GroupArtifactVersion;

/**
 * {@link dslynko.GitverModelProcessor} содержит все необходимые данные - вычисленные версии,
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
        try {
            var moduleId = GroupArtifactVersion.of(project.getModel()).getShort();
            var taggable = (Boolean) project.getContextValue(GitverContext.TAGGABLE);
            if (taggable == null) {
                throw new MojoExecutionException("Unable to retrieve processed by gitver-extension info for " + moduleId);
            }

            if (!taggable) {
                log.info("Skipping {} as not tagged in current gitver-extension configuration", moduleId);
                return;
            }

            var tag = (String) project.getContextValue(GitverContext.TAG_NAME);
            var message = (String) project.getContextValue(GitverContext.TAG_MESSAGE);
            var git = new Git(project.getFile());

            var tagExists = git.execute("rev-parse", "-q", "--verify", "refs/tags/" + tag + "^{commit}") == 0;
            if (tagExists) {
                log.info("Tag '{}' already exists, skipping creation", tag);
            } else {
                var commitHash = (String) project.getContextValue(GitverContext.TAG_COMMIT);
                if (commitHash == null || commitHash.isEmpty()) {
                    throw new MojoExecutionException(moduleId + " or any of it dependencies is in dirty state, unable to tag");
                }

                log.info("Creating tag '{}' with message '{}'", tag, message);
                git.execute("tag", "-a", tag, "-m", message, commitHash);
                git.execute("push", "origin", "refs/tags/" + tag);
            }
        } catch (Exception e) {
            if (e instanceof MojoExecutionException me) {
                throw me;
            }

            log.error("Failed to create or push tag", e);
            throw new MojoExecutionException("Error during tag creation", e);
        }
    }
}
