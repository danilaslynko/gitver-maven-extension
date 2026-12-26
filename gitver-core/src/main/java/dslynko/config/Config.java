package dslynko.config;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.Accessors;
import dslynko.config.xml.CommaSeparatedStringToListDeserializer;
import dslynko.config.xml.EmptyFieldToTrueDeserializer;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@Accessors(chain = true)
@ToString
public class Config {

    private IncrementStrategy strategy;
    private String versionFormat;
    private String tagFormat;
    private String tagMessage;
    private String snapshotSuffix;
    private String buildMetaFormat;
    @JsonDeserialize(using = EmptyFieldToTrueDeserializer.class)
    private Boolean forbidRelease;
    @JsonDeserialize(using = EmptyFieldToTrueDeserializer.class)
    private Boolean uniVersion;
    private String uniVersionRoot;
    @JsonDeserialize(using = CommaSeparatedStringToListDeserializer.class)
    private List<String> excludePaths = new ArrayList<>();
}
