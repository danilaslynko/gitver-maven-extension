package dslynko.config.xml;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlElementWrapper;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlRootElement;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import dslynko.config.Config;

import java.util.ArrayList;
import java.util.List;

@JacksonXmlRootElement(localName = "config")
@Slf4j
@Data
public class ConfigRootXml {

    @JacksonXmlProperty(localName = "branch")
    @JacksonXmlElementWrapper(useWrapping = false)
    private List<BranchXml> branch = new ArrayList<>();
    @JsonUnwrapped
    private Config config;
}
