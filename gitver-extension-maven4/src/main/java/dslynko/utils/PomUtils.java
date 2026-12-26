package dslynko.utils;

import org.apache.maven.model.InputSource;
import org.apache.maven.model.Model;
import org.apache.maven.model.io.xpp3.MavenXpp3ReaderEx;

import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

public class PomUtils {

    private static final String MODEL_VERSION_4_0_0 = "4.0.0";
    private static final String POM_NAMESPACE_PREFIX = "http://maven.apache.org/POM/";

    // Запоминает позиции элементов: без них пустой <subprojects/> не отличить от отсутствующего
    private static final MavenXpp3ReaderEx reader = new MavenXpp3ReaderEx();

    public static File findPom(File base, String extra) {
        var modulePomFile = new File(base, extra);
        if (modulePomFile.isDirectory()) {
            modulePomFile = new File(modulePomFile, "pom.xml");
        }
        return modulePomFile.toPath().normalize().toFile();
    }

    public static Set<File> getProjectModules(Model model) {
        var modules = new HashSet<File>();

        for (var module : model.getModules()) {
            modules.add(findPom(model.getProjectDirectory(), module));
        }

        for (var module : model.getDelegate().getSubprojects()) {
            modules.add(findPom(model.getProjectDirectory(), module));
        }
        for (var profile : model.getProfiles()) {
            for (var module : profile.getDelegate().getSubprojects()) {
                modules.add(findPom(model.getProjectDirectory(), module));
            }
            for (var module : profile.getModules()) {
                modules.add(findPom(model.getProjectDirectory(), module));
            }
        }
        if (isSubprojectDiscoveryEnabled(model)) {
            modules.addAll(discoverSubprojects(model.getProjectDirectory()));
        }

        return modules.stream().filter(File::exists).collect(Collectors.toSet());
    }

    /**
     * Условия те же, что в {@code DefaultModelBuilder} Maven 4. Списки модулей в профилях
     * на автообнаружение не влияют, а пустой {@code <subprojects/>} его отключает.
     */
    private static boolean isSubprojectDiscoveryEnabled(Model model) {
        var delegate = model.getDelegate();
        return delegate.getLocation("subprojects") == null
                && delegate.getLocation("modules") == null
                && "pom".equals(model.getPackaging())
                && !MODEL_VERSION_4_0_0.equals(getModelVersion(model));
    }

    private static String getModelVersion(Model model) {
        if (model.getModelVersion() != null) {
            return model.getModelVersion();
        }
        var namespace = model.getDelegate().getNamespaceUri();
        if (namespace != null && namespace.startsWith(POM_NAMESPACE_PREFIX)) {
            return namespace.substring(POM_NAMESPACE_PREFIX.length());
        }
        return MODEL_VERSION_4_0_0;
    }

    private static Set<File> discoverSubprojects(File projectDirectory) {
        try (var files = Files.list(projectDirectory.toPath())) {
            return files.filter(Files::isDirectory)
                    .map(directory -> directory.resolve("pom.xml").toFile())
                    .filter(File::isFile)
                    .collect(Collectors.toSet());
        } catch (IOException e) {
            throw new RuntimeException("Unable to discover subprojects directory=" + projectDirectory, e);
        }
    }

    /**
     * Локальный POM родителя или {@code null}, если его нет или поиск отключён пустым {@code relativePath}.
     */
    public static File findParentPom(Model model) {
        if (model.getParent() == null) {
            return null;
        }
        // Maven 4 leaves an omitted relativePath null. An explicit empty path disables local lookup.
        var relativePath = model.getParent().getRelativePath();
        if ("".equals(relativePath)) {
            return null;
        }
        var parentPom = findPom(model.getProjectDirectory(), relativePath == null ? ".." : relativePath);
        return parentPom.isFile() ? parentPom : null;
    }

    /**
     * Читает POM и дополняет опущенные координаты {@code <parent>} из локального родителя, как это делает Maven 4.
     */
    public static Model readModel(File pomFile) {
        return readModel(pomFile, new HashSet<>());
    }

    private static Model readModel(File pomFile, Set<File> activeReads) {
        if (!activeReads.add(pomFile.getAbsoluteFile().toPath().normalize().toFile())) {
            throw new IllegalStateException("Parent POMs form a cycle pom=" + pomFile);
        }
        var model = parseModel(pomFile);
        inferParentCoordinates(model, activeReads);
        return model;
    }

    private static Model parseModel(File pomFile) {
        try (var fileReader = new FileReader(pomFile)) {
            var source = new InputSource();
            source.setLocation(pomFile.getPath());
            var model = reader.read(fileReader, true, source);
            model.setPomFile(pomFile);
            return model;
        } catch (Exception e) {
            throw new RuntimeException("Unable to read pom=" + pomFile + ": " + e.getMessage(), e);
        }
    }

    private static void inferParentCoordinates(Model model, Set<File> activeReads) {
        var parent = model.getParent();
        if (parent == null || (parent.getGroupId() != null && parent.getArtifactId() != null
                && parent.getVersion() != null)) {
            return;
        }
        var parentPom = findParentPom(model);
        if (parentPom == null) {
            return;
        }
        var actual = GroupArtifactVersion.of(readModel(parentPom, activeReads));
        if (matches(parent.getGroupId(), actual.getGroupId())
                && matches(parent.getArtifactId(), actual.getArtifactId())
                && matches(parent.getVersion(), actual.getVersion())) {
            parent.setGroupId(actual.getGroupId());
            parent.setArtifactId(actual.getArtifactId());
            parent.setVersion(actual.getVersion());
        }
    }

    private static boolean matches(String declared, String actual) {
        return declared == null || declared.equals(actual);
    }
}
