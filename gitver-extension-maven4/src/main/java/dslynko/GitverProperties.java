package dslynko;

import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

public class GitverProperties {

    public static void publish(Properties userProperties,
                               Map<String, GitverVersionedModuleInfo> modules,
                               Map<String, String> declaredVersions,
                               String rootId,
                               String versionFormat) {
        var root = modules.get(rootId);
        if (root != null) {
            userProperties.putIfAbsent("gitver.version", getVersion(root, declaredVersions, versionFormat));
        }

        Map<String, Integer> artifactCounts = new HashMap<>();
        for (var info : modules.values()) {
            artifactCounts.merge(info.getModule().artifactId(), 1, Integer::sum);
        }
        for (var info : modules.values()) {
            String artifactId = info.getModule().artifactId();
            if (artifactCounts.getOrDefault(artifactId, 0) == 1) {
                userProperties.putIfAbsent("gitver." + artifactId + ".version",
                        getVersion(info, declaredVersions, versionFormat));
            }
        }
    }

    /**
     * Выражение раскрывает Maven, и само оно может ссылаться на {@code gitver.version}, поэтому для него
     * публикуется вычисленная версия.
     */
    private static String getVersion(GitverVersionedModuleInfo info, Map<String, String> declaredVersions,
                                     String versionFormat) {
        var declared = declaredVersions.get(info.getModule().id());
        if (declared != null && !isExpression(declared)) {
            return declared;
        }
        return info.getCurrentVersionString(versionFormat);
    }

    public static boolean isExpression(String version) {
        return version.contains("${");
    }

    public static boolean isManaged(String declaredVersion) {
        return declaredVersion == null;
    }
}
