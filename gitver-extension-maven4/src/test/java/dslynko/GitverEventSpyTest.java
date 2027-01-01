package dslynko;

import dslynko.utils.ConfigUtils;
import org.apache.maven.execution.DefaultMavenExecutionRequest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GitverEventSpyTest {

    private final GitverVersioning versioning = new GitverVersioning();
    private final GitverEventSpy spy = new GitverEventSpy(versioning);

    /**
     * Пользовательские свойства Maven передаёт в JVM тестов и во вложенные сборки, и там они включили бы релиз.
     */
    @Test
    void shouldEnableReleaseWithoutUserProperty() {
        var request = new DefaultMavenExecutionRequest();
        request.setGoals(List.of("gitver-extension:release"));

        spy.onEvent(request);

        assertThat(request.getUserProperties()).doesNotContainKey(ConfigUtils.GITVER_RELEASE_PROPERTY);
        assertThat(versioning.isReleaseGoal()).isTrue();
        assertThat(request.getGoals()).hasSize(4).contains("clean", "verify");
    }

    @Test
    void shouldNotEnableReleaseForOtherGoals() {
        var request = new DefaultMavenExecutionRequest();
        request.setGoals(List.of("gitver-extension:tag"));

        spy.onEvent(request);

        assertThat(versioning.isReleaseGoal()).isFalse();
    }
}
