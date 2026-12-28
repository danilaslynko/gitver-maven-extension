package dslynko.mojo;

import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import dslynko.GitverContext;
import dslynko.GitverRelease;

/**
 * Запрет релиза на ветке считает расширение и кладёт в контекст проекта - см. {@link GitverContext}.
 * Состояние рабочего дерева проверяется здесь: это состояние на момент запуска, а не решение,
 * принятое расширением раньше.
 */
@Mojo(name = PreReleaseChecksMojo.GOAL, threadSafe = true)
public class PreReleaseChecksMojo extends AbstractMojo {

    public static final String GOAL = "prerelease-checks";

    @Parameter(defaultValue = "${project}", required = true, readonly = true)
    private MavenProject project;

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        var forbidden = (Boolean) project.getContextValue(GitverContext.RELEASE_FORBIDDEN);
        if (forbidden == null) {
            throw new MojoExecutionException("Missing Gitver context for " + project.getArtifactId());
        }
        try {
            var failure = GitverRelease.check(project.getBasedir(), forbidden);
            if (failure.isPresent()) {
                throw new MojoFailureException(failure.get());
            }
        } catch (RuntimeException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        }
    }
}
