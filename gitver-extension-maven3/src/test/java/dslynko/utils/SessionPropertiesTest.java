package dslynko.utils;

import org.apache.maven.execution.MavenSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;
import static org.assertj.core.api.Assumptions.assumeThat;

class SessionPropertiesTest {

    private static final String PROPERTY = "gitver-extension.test-property";

    @AfterEach
    void tearDown() {
        System.clearProperty(PROPERTY);
    }

    @Test
    void shouldReadJvmSystemPropertyWithoutSession() {
        System.setProperty(PROPERTY, "value");

        assertThat(SessionProperties.getProperty((MavenSession) null, PROPERTY)).isEqualTo("value");
    }

    @Test
    void shouldReturnNullForMissingPropertyWithoutSession() {
        assertThat(SessionProperties.getProperty((MavenSession) null, PROPERTY)).isNull();
    }

    @Test
    void shouldReadEnvironmentWithoutSession() {
        var path = System.getenv("PATH");
        assumeThat(path).isNotNull();

        assertThat(SessionProperties.getProperty((MavenSession) null, "env.PATH")).isEqualTo(path);
    }

    @Test
    void shouldProvideEmptyUserPropertiesWithoutSession() {
        assertThat(SessionProperties.getUserProperties(null)).isEmpty();
        assertThat(SessionProperties.getSystemProperties(null)).containsKey("java.version");
    }
}
