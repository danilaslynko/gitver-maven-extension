package dslynko.config.xml;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import lombok.experimental.Accessors;
import dslynko.config.Config;

import java.util.List;
import java.util.stream.Stream;

@Getter
@Setter
@Accessors(chain = true)
public class BranchXml {
    private final List<String> patterns;
    @JsonUnwrapped
    private Config config;

    public BranchXml(@JacksonXmlProperty(localName = "pattern", isAttribute = true) @NonNull String pattern) {
        this.patterns = Stream.of(pattern.split("\\s*,\\s*")).filter(s -> !s.isEmpty()).toList();
    }
}
