package dslynko;

import com.github.zafarkhaja.semver.Version;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.With;
import lombok.experimental.Accessors;
import lombok.extern.slf4j.Slf4j;
import org.codehaus.plexus.util.StringUtils;
import dslynko.utils.GitLogEntry;
import dslynko.utils.Interpolation;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

@Slf4j
@Data
@With
@NoArgsConstructor
@AllArgsConstructor
@Accessors(chain = true)
public class GitverVersionedModuleInfo {

    public static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\$\\{(.+?)\\}");

    public static final String VERSION_MAJOR_REGEX = "(?<versionMajor>\\d+)";
    public static final String VERSION_MINOR_REGEX = "(?<versionMinor>\\d+)";
    public static final String VERSION_DOTMINOR_REGEX = "(?:\\.(?<versionMinor>\\d+))?";
    public static final String VERSION_PATCH_REGEX = "(?<versionPatch>\\d+)";
    public static final String VERSION_DOTPATCH_REGEX = "(?:\\.(?<versionPatch>\\d+))?";
    public static final String VERSION_PRERELEASE_REGEX = "(?<versionPrerelease>[A-Za-z0-9.-]+)";
    public static final String VERSION_MINUSPRERELEASE_REGEX = "(?:-(?<versionPrerelease>[A-Za-z0-9.-]+))?";
    public static final String VERSION_BUILD_REGEX = "(?<versionBuild>[A-Za-z0-9.-]+)";
    public static final String VERSION_PLUSBUILD_REGEX = "(?:\\+(?<versionBuild>[A-Za-z0-9.-]+))?";
    public static final String VERSION_FULL_REGEX =
            "(?<version>%s\\.%s\\.%s%s%s)".formatted(VERSION_MAJOR_REGEX, VERSION_MINOR_REGEX, VERSION_PATCH_REGEX, VERSION_MINUSPRERELEASE_REGEX, VERSION_PLUSBUILD_REGEX);

    private static final Pattern LENIENT_VERSION_PATTERN = Pattern.compile(
            VERSION_MAJOR_REGEX + VERSION_DOTMINOR_REGEX + VERSION_DOTPATCH_REGEX
                    + VERSION_MINUSPRERELEASE_REGEX + VERSION_PLUSBUILD_REGEX);

    private GitverModule module;
    private GitLogEntry lastCommit;
    private Version currentVersion;
    private String lastReleasedTag;
    private Version lastReleasedVersion;
    private String lastReleasedCommit;

    public boolean isChanged() {
        return !Objects.equals(lastReleasedVersion, currentVersion);
    }

    public String getCurrentVersionString(String format) {
        return Interpolation.interpolate(format, getCurrentVersionPlaceholders());
    }

    public Map<String, Object> getCurrentVersionPlaceholders() {
        return getVersionPlaceholders(currentVersion);
    }

    /**
     * Плейсхолдеры для версии, указанной в pom. Она не обязана быть semver: {@code ${version}} выводится
     * дословно, а составных частей нет, если разобрать версию не удалось.
     */
    public static Map<String, Object> getVersionPlaceholders(String version) {
        var res = new LinkedHashMap<String, Object>();
        try {
            var parsed = tryParseVersion(LENIENT_VERSION_PATTERN, version);
            if (parsed != null) {
                res.putAll(getVersionPlaceholders(parsed));
            }
        } catch (RuntimeException e) {
            log.debug("version is not semver version={}", version, e);
        }
        res.put("version", version);
        res.put("project.version", version);
        return res;
    }

    public static Map<String, Object> getVersionPlaceholders(Version version) {
        var res = new LinkedHashMap<String, Object>();

        res.put("version", version.toString());
        res.put("project.version", version.toString());

        res.put("version.major", String.valueOf(version.majorVersion()));
        res.put("project.version.major", String.valueOf(version.majorVersion()));

        res.put("version.minor", String.valueOf(version.minorVersion()));
        res.put("project.version.minor", String.valueOf(version.minorVersion()));
        res.put("version.dotminor", "." + version.minorVersion());
        res.put("project.version.dotminor", "." + version.minorVersion());

        res.put("version.patch", String.valueOf(version.patchVersion()));
        res.put("project.version.patch", String.valueOf(version.patchVersion()));
        res.put("version.dotpatch", "." + version.patchVersion());
        res.put("project.version.dotpatch", "." + version.patchVersion());

        res.put("version.prerelease", version.preReleaseVersion().orElse(""));
        res.put("project.version.prerelease", version.preReleaseVersion().orElse(""));
        res.put("version.minusprerelease", version.preReleaseVersion().map(s -> "-" + s).orElse(""));
        res.put("project.version.minusprerelease", version.preReleaseVersion().map(s -> "-" + s).orElse(""));

        res.put("version.build", version.buildMetadata().orElse(""));
        res.put("project.version.build", version.buildMetadata().orElse(""));
        res.put("version.plusbuild", version.buildMetadata().map(s -> "+" + s).orElse(""));
        res.put("project.version.plusbuild", version.buildMetadata().map(s -> "+" + s).orElse(""));

        return res;
    }

    public static Pattern convertFormatToPattern(String format, Map<String, String> extraPlaceholders) {
        var regex = new StringBuilder();
        var matcher = PLACEHOLDER_PATTERN.matcher(format);

        int lastIndex = 0;
        while (matcher.find()) {
            var literalText = format.substring(lastIndex, matcher.start());
            regex.append(Pattern.quote(literalText));

            var field = matcher.group(1);
            var replacement = switch (field) {
                case "version", "project.version" -> VERSION_FULL_REGEX;
                case "version.major", "project.version.major" -> VERSION_MAJOR_REGEX;
                case "version.minor", "project.version.minor" -> VERSION_MINOR_REGEX;
                case "version.dotminor", "project.version.dotminor" -> VERSION_DOTMINOR_REGEX;
                case "version.patch", "project.version.patch" -> VERSION_PATCH_REGEX;
                case "version.dotpatch", "project.version.dotpatch" -> VERSION_DOTPATCH_REGEX;
                case "version.prerelease", "project.version.prerelease" -> VERSION_PRERELEASE_REGEX;
                case "version.minusprerelease", "project.version.minusprerelease" -> VERSION_MINUSPRERELEASE_REGEX;
                case "version.build", "project.version.build" -> VERSION_BUILD_REGEX;
                case "version.plusbuild", "project.version.plusbuild" -> VERSION_PLUSBUILD_REGEX;
                default -> extraPlaceholders.get(field);
            };

            if (replacement == null) {
                throw new IllegalArgumentException("Unknown tag format placeholder: " + field);
            }

            regex.append(replacement);
            lastIndex = matcher.end();
        }

        var remainingText = format.substring(lastIndex);
        regex.append(Pattern.quote(remainingText));
        var pattern = Pattern.compile(regex.toString());

        if (!hasNamedGroup(pattern, "version") &&
                !hasNamedGroup(pattern, "versionMajor") &&
                !hasNamedGroup(pattern, "versionMinor") &&
                !hasNamedGroup(pattern, "versionPatch")) {
            throw new RuntimeException("No version info in format");
        }

        return pattern;
    }

    /**
     * Replacement for {@code Pattern.namedGroups()}, which is missing before Java 20. The pattern is
     * built by {@link #convertFormatToPattern} from quoted literals and known groups, so looking up
     * the group declaration in the pattern text is enough.
     */
    private static boolean hasNamedGroup(Pattern pattern, String name) {
        return pattern.pattern().contains("(?<" + name + ">");
    }

    public static Version tryParseVersion(Pattern pattern, String str) {
        var m = pattern.matcher(str);
        if (!m.matches())
            return null;

        if (hasNamedGroup(pattern, "version")) {
            var version = m.group("version");
            return Version.parse(version);
        }

        var major = 0;
        var minor = 0;
        var patch = 0;
        String prerelease = null;
        String build = null;
        if (hasNamedGroup(pattern, "versionMajor")) {
            var group = m.group("versionMajor");
            if (StringUtils.isNotEmpty(group)) {
                major = Integer.parseInt(group);
            }
        }
        if (hasNamedGroup(pattern, "versionMinor")) {
            var group = m.group("versionMinor");
            if (StringUtils.isNotEmpty(group)) {
                minor = Integer.parseInt(group);
            }
        }
        if (hasNamedGroup(pattern, "versionPatch")) {
            var group = m.group("versionPatch");
            if (StringUtils.isNotEmpty(group)) {
                patch = Integer.parseInt(group);
            }
        }
        if (hasNamedGroup(pattern, "versionPrerelease")) {
            prerelease = m.group("versionPrerelease");
            if (prerelease != null && prerelease.isBlank()) {
                prerelease = null;
            }
        }
        if (hasNamedGroup(pattern, "versionBuild")) {
            build = m.group("versionBuild");
            if (build != null && build.isBlank()) {
                build = null;
            }
        }
        return Version.of(major, minor, patch, prerelease, build);
    }
}
