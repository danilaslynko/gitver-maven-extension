package dslynko;

import org.apache.maven.api.model.Model;
import org.apache.maven.api.spi.ModelTransformer;

import javax.inject.Named;
import javax.inject.Singleton;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;

@Named
@Singleton
public class GitverModelProcessor extends GitverVersioning implements ModelTransformer {
    @Override
    public synchronized Model transformFileModel(Model model) {
        var pom = model.getPomFile();
        if (pom == null || !Files.isRegularFile(pom)) {
            return model;
        }
        try {
            // Maven 4 exposes a mutable compatibility view of the immutable API model.
            var result = processModel(new org.apache.maven.model.Model(model));
            return result.getDelegate().withPomFile(pom);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot process " + pom, e);
        }
    }
}
