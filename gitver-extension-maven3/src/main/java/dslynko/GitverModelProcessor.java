package dslynko;

import org.apache.maven.building.Source;
import org.apache.maven.model.Model;
import org.apache.maven.model.building.ModelProcessor;

import javax.inject.Inject;
import javax.inject.Named;
import javax.inject.Singleton;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

@Named("core-default")
@Singleton
public class GitverModelProcessor implements ModelProcessor {
    private final GitverVersioning versioning;

    @Inject
    public GitverModelProcessor(GitverVersioning versioning) {
        this.versioning = versioning;
    }

    private ModelProcessor delegatedModelProcessor;

    @Inject
    void setDelegatedModelProcessor(List<ModelProcessor> modelProcessors) {
        this.delegatedModelProcessor = modelProcessors.stream()
                .filter(modelProcessor -> !Objects.equals(modelProcessor, this))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Unable to find default ModelProcessor"));
    }

    @Override
    public File locatePom(File projectDirectory) {
        return delegatedModelProcessor.locatePom(projectDirectory);
    }

    @Override
    public Model read(File input, Map<String, ?> options) throws IOException {
        return processModel(delegatedModelProcessor.read(input, options), options).clone();
    }

    @Override
    public Model read(Reader input, Map<String, ?> options) throws IOException {
        return processModel(delegatedModelProcessor.read(input, options), options).clone();
    }

    @Override
    public Model read(InputStream input, Map<String, ?> options) throws IOException {
        return processModel(delegatedModelProcessor.read(input, options), options).clone();
    }

    private Model processModel(Model model, Map<String, ?> options) throws IOException {
        var pomSource = (Source) options.get(ModelProcessor.SOURCE);
        if (pomSource != null) {
            model.setPomFile(new File(pomSource.getLocation()));
        } else {
            return model;
        }

        return versioning.processModel(model);
    }
}
