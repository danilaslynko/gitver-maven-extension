package dslynko.utils;

import org.apache.maven.execution.MavenSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;
import static org.assertj.core.api.Assumptions.assumeThat;

class ConfigUtilsTest {

    private static final String PROPERTY = "gitver-extension.test-property";

    @AfterEach
    void tearDown() {
        System.clearProperty(PROPERTY);
    }

    @Test
    void shouldReadJvmSystemPropertyWithoutSession() {
        System.setProperty(PROPERTY, "value");

        assertThat(ConfigUtils.getProperty((MavenSession) null, PROPERTY)).isEqualTo("value");
    }

    @Test
    void shouldReturnNullForMissingPropertyWithoutSession() {
        assertThat(ConfigUtils.getProperty((MavenSession) null, PROPERTY)).isNull();
    }

    @Test
    void shouldReadEnvironmentWithoutSession() {
        var path = System.getenv("PATH");
        assumeThat(path).isNotNull();

        assertThat(ConfigUtils.getProperty((MavenSession) null, "env.PATH")).isEqualTo(path);
    }

    @Test
    void shouldProvideEmptyUserPropertiesWithoutSession() {
        assertThat(ConfigUtils.getUserProperties(null)).isEmpty();
        assertThat(ConfigUtils.getSystemProperties(null)).containsKey("java.version");
    }
}
