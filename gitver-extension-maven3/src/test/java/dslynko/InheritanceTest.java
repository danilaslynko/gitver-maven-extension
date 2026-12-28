package dslynko;

import org.junit.jupiter.api.Test;
import org.junit.platform.commons.support.ReflectionSupport;

import static org.assertj.core.api.Assertions.assertThat;

class InheritanceTest {
    @Test
    void projectClassesMayOnlyExtendExternalClasses() {
        var classes = ReflectionSupport.findAllClassesInPackage("dslynko", type -> true, name -> true);
        assertThat(classes).contains(GitverVersioning.class, GitverModelProcessor.class);
        assertThat(classes).noneMatch(type -> classes.contains(type.getSuperclass()));
    }
}
