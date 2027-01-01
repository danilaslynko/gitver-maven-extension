package dslynko.config;

import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.Accessors;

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
    private Boolean forbidRelease;
    private Boolean uniVersion;
    private String uniVersionRoot;
    private String releaseLifecycleGoal;
    private List<String> excludePaths = new ArrayList<>();
}
