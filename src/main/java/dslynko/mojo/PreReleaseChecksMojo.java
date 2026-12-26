package dslynko.mojo;

import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import dslynko.GitverContext;
import dslynko.utils.Git;

/**
 * Запрет релиза на ветке считает расширение и кладёт в контекст проекта - см. {@link GitverContext}.
 * Состояние рабочего дерева проверяется здесь: это состояние на момент запуска, а не решение,
 * принятое расширением раньше.
 */
@Mojo(name = PreReleaseChecksMojo.GOAL)
public class PreReleaseChecksMojo extends AbstractMojo {

    public static final String GOAL = "prerelease-checks";

    @Parameter(defaultValue = "${project}", required = true, readonly = true)
    private MavenProject project;

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        try {
            var releaseForbidden = (Boolean) project.getContextValue(GitverContext.RELEASE_FORBIDDEN);
            if (releaseForbidden == null) {
                throw new MojoExecutionException("Unable to retrieve processed by gitver-extension info for " + project.getArtifactId());
            }

            if (releaseForbidden) {
                throw new MojoFailureException("Releases are forbidden on this branch");
            }

            var git = new Git(project.getFile());
            var status = git.executeAndGetOutput("status", "--porcelain", "--untracked-files=no");
            if (!status.isEmpty()) {
                throw new MojoFailureException("Repository contains uncommitted changes");
            }
        } catch (Exception e) {
            getLog().error(e);
            if (e instanceof MojoFailureException mfe) {
                throw mfe;
            }
            if (e instanceof MojoExecutionException mee) {
                throw mee;
            }
            throw new MojoExecutionException(e.getMessage(), e);
        }
    }
}
