package dslynko.config.xml;

import dslynko.config.Config;
import lombok.Getter;

import java.util.List;
import java.util.stream.Stream;

@Getter
public class BranchXml {
    private final List<String> patterns;
    private final Config config;

    public BranchXml(String pattern, Config config) {
        this.patterns = Stream.of(pattern.split("\\s*,\\s*")).filter(s -> !s.isEmpty()).toList();
        this.config = config;
    }
}
