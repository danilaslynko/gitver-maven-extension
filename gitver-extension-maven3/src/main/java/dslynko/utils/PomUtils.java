package dslynko.utils;

import lombok.extern.slf4j.Slf4j;
import org.apache.maven.model.Model;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;
import org.apache.maven.model.io.xpp3.MavenXpp3Writer;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
public class PomUtils {

    private static final MavenXpp3Reader reader = new MavenXpp3Reader();
    private static final MavenXpp3Writer writer = new MavenXpp3Writer();

    public static File findPom(File base, String extra) {
        var modulePomFile = new File(base, extra);
        if (modulePomFile.isDirectory()) {
            modulePomFile = new File(modulePomFile, "pom.xml");
        }
        return modulePomFile;
    }

    public static Set<File> getProjectModules(Model model) {
        var modules = new HashSet<File>();

        for (var module : model.getModules()) {
            modules.add(findPom(model.getProjectDirectory(), module));
        }

        for (var profile : model.getProfiles()) {
            for (var module : profile.getModules()) {
                modules.add(findPom(model.getProjectDirectory(), module));
            }
        }

        return modules.stream().filter(File::exists).collect(Collectors.toSet());
    }

    public static Model readModel(File pomFile) {
        try (var fileReader = new FileReader(pomFile)) {
            var model = reader.read(fileReader);
            model.setPomFile(pomFile);
            return model;
        } catch (Exception e) {
            throw new RuntimeException("Unable to read pom=" + pomFile + ": " + e.getMessage(), e);
        }
    }

    public static File writePom(Model model, String fileName) {
        var file = new File(model.getProjectDirectory(), fileName).getAbsoluteFile();
        log.debug("{}: generating {}", GroupArtifactVersion.of(model).getShort(), file);
        try (var os = new BufferedOutputStream(new FileOutputStream(file))) {
            writer.write(os, model);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        return file;
    }
}
