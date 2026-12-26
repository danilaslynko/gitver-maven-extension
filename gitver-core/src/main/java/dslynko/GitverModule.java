package dslynko;

import lombok.Getter;
import lombok.ToString;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * Paths are relative to the Git worktree. Dependencies refer to other modules by id.
 */
@Getter
@ToString
@Accessors(fluent = true)
public class GitverModule {
    private final String groupId;
    private final String artifactId;
    private final String gitRootRelativePath;
    private final List<String> excludedPaths;
    private final List<String> dependencies;

    public GitverModule(String groupId, String artifactId, String gitRootRelativePath,
                        List<String> excludedPaths, List<String> dependencies) {
        this.groupId = groupId;
        this.artifactId = artifactId;
        this.gitRootRelativePath = gitRootRelativePath;
        this.excludedPaths = List.copyOf(excludedPaths);
        this.dependencies = List.copyOf(dependencies);
    }

    public String id() {
        return groupId + ":" + artifactId;
    }
}
