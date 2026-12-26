package dslynko.config.xml;

import dslynko.config.Config;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class ConfigRootXml {

    private final List<BranchXml> branch = new ArrayList<>();
    private final Config config = new Config();
}
