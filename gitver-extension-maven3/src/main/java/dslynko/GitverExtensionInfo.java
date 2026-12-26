package dslynko;

import dslynko.utils.GroupArtifactVersion;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

public class GitverExtensionInfo {

    private static final GroupArtifactVersion gav = loadProperties();

    private static GroupArtifactVersion loadProperties() {
        var properties = new Properties();
        try (InputStream inputStream = GitverExtensionInfo.class.getResourceAsStream("/mavenBuild.properties")) {
            properties.load(inputStream);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        return new GroupArtifactVersion(
                properties.getProperty("project.groupId"),
                properties.getProperty("project.artifactId"),
                properties.getProperty("project.version")
        );
    }

    public static String projectGroupId() {
        return gav.getGroupId();
    }

    public static String projectArtifactId() {
        return gav.getArtifactId();
    }

    public static String projectVersion() {
        return gav.getVersion();
    }

    public static GroupArtifactVersion projectId() {
        return gav;
    }
}
