package dslynko.utils;

import lombok.EqualsAndHashCode;
import lombok.Getter;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Model;
import org.apache.maven.model.Parent;


@Getter
@EqualsAndHashCode
public class GroupArtifactVersion {
    private final String groupId;
    private final String artifactId;
    private final String version;
    private final String _short;

    public GroupArtifactVersion(String groupId, String artifactId, String version) {
        this.groupId = groupId;
        this.artifactId = artifactId;
        this.version = version;
        this._short = groupId + ":" + artifactId;
    }

    public String getShort() {
        return _short;
    }

    @Override
    public String toString() {
        return String.format("%s:%s:%s", groupId, artifactId, version);
    }

    public static GroupArtifactVersion of(Model model) {

        String groupId = model.getGroupId();
        String artifactId = model.getArtifactId();
        String version = model.getVersion();

        Parent parent = model.getParent();
        if (parent != null) {
            if (groupId == null) {
                groupId = parent.getGroupId();
            }
            if (version == null) {
                version = parent.getVersion();
            }
        }

        return new GroupArtifactVersion(groupId, artifactId, version);
    }

    public static GroupArtifactVersion of(Dependency dependency) {
        return new GroupArtifactVersion(dependency.getGroupId(), dependency.getArtifactId(), dependency.getVersion());
    }

    public static GroupArtifactVersion of(Parent parent) {
        return new GroupArtifactVersion(parent.getGroupId(), parent.getArtifactId(), parent.getVersion());
    }

}
