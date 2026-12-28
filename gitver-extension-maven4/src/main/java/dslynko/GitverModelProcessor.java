package dslynko;

import org.apache.maven.api.model.Model;
import org.apache.maven.api.spi.ModelTransformer;

import javax.inject.Inject;
import javax.inject.Named;
import javax.inject.Singleton;

@Named
@Singleton
public class GitverModelProcessor implements ModelTransformer {
    private final GitverVersioning versioning;

    @Inject
    public GitverModelProcessor(GitverVersioning versioning) {
        this.versioning = versioning;
    }

    @Override
    public Model transformFileModel(Model model) {
        var pom = model.getPomFile();
        if (pom == null || !GitverProperties.isManaged(model.getVersion())) {
            return model;
        }
        var version = versioning.versionFor(pom);
        return version == null ? model : model.withVersion(version);
    }
}
