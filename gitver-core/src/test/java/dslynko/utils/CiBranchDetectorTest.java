package dslynko.utils;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CiBranchDetectorTest {

    private static CiBranch detect(Map<String, String> env) {
        return CiBranchDetector.detect(env, () -> List.of("origin", "upstream"));
    }

    private static void assertBranch(CiBranch actual, String ci, String variable, String name) {
        assertThat(actual).isNotNull();
        assertThat(actual.isTag()).isFalse();
        assertThat(actual.getCi()).isEqualTo(ci);
        assertThat(actual.getVariable()).isEqualTo(variable);
        assertThat(actual.getName()).isEqualTo(name);
    }

    private static void assertTag(CiBranch actual, String variable, String name) {
        assertThat(actual).isNotNull();
        assertThat(actual.isTag()).isTrue();
        assertThat(actual.getVariable()).isEqualTo(variable);
        assertThat(actual.getName()).isEqualTo(name);
    }

    @Test
    void shouldReturnNullOutsideCi() {
        assertThat(detect(Map.of("HOME", "/home/user", "CI", "true"))).isNull();
    }

    @Test
    void gitHubActionsPush() {
        var env = Map.of("GITHUB_ACTIONS", "true", "GITHUB_REF", "refs/heads/feature/x", "GITHUB_REF_NAME", "feature/x");
        assertBranch(detect(env), "GitHub Actions", "GITHUB_REF", "feature/x");
    }

    @Test
    void gitHubActionsPullRequestUsesHeadRef() {
        var env = Map.of("GITHUB_ACTIONS", "true", "GITHUB_REF", "refs/pull/12/merge", "GITHUB_REF_NAME", "12/merge",
                "GITHUB_HEAD_REF", "feature/x", "GITHUB_BASE_REF", "main");
        assertBranch(detect(env), "GitHub Actions", "GITHUB_HEAD_REF", "feature/x");
    }

    @Test
    void gitHubActionsPullRequestRefIsNotBranch() {
        var env = Map.of("GITHUB_ACTIONS", "true", "GITHUB_REF", "refs/pull/12/merge", "GITHUB_HEAD_REF", "");
        assertThat(detect(env)).isNull();
    }

    @Test
    void gitHubActionsTag() {
        var env = Map.of("GITHUB_ACTIONS", "true", "GITHUB_REF", "refs/tags/v1.2.3");
        assertTag(detect(env), "GITHUB_REF", "v1.2.3");
    }

    @Test
    void gitLabBranchPipeline() {
        var env = Map.of("GITLAB_CI", "true", "CI_COMMIT_BRANCH", "release/1.x", "CI_COMMIT_REF_NAME", "release/1.x");
        assertBranch(detect(env), "GitLab CI", "CI_COMMIT_BRANCH", "release/1.x");
    }

    @Test
    void gitLabMergeRequestUsesSourceBranch() {
        var env = Map.of("GITLAB_CI", "true", "CI_MERGE_REQUEST_SOURCE_BRANCH_NAME", "feature/x",
                "CI_MERGE_REQUEST_TARGET_BRANCH_NAME", "main");
        assertBranch(detect(env), "GitLab CI", "CI_MERGE_REQUEST_SOURCE_BRANCH_NAME", "feature/x");
    }

    @Test
    void gitLabExternalPullRequest() {
        var env = Map.of("GITLAB_CI", "true", "CI_EXTERNAL_PULL_REQUEST_SOURCE_BRANCH_NAME", "feature/x",
                "CI_EXTERNAL_PULL_REQUEST_TARGET_BRANCH_NAME", "main");
        assertBranch(detect(env), "GitLab CI", "CI_EXTERNAL_PULL_REQUEST_SOURCE_BRANCH_NAME", "feature/x");
    }

    @Test
    void gitLabTag() {
        var env = Map.of("GITLAB_CI", "true", "CI_COMMIT_TAG", "v1.2.3", "CI_COMMIT_REF_NAME", "v1.2.3");
        assertTag(detect(env), "CI_COMMIT_TAG", "v1.2.3");
    }

    @Test
    void jenkinsMultibranch() {
        var env = Map.of("JENKINS_URL", "https://ci/", "BRANCH_NAME", "feature/x", "GIT_BRANCH", "feature/x");
        assertBranch(detect(env), "Jenkins", "BRANCH_NAME", "feature/x");
    }

    @Test
    void jenkinsPullRequestUsesChangeBranch() {
        var env = Map.of("JENKINS_URL", "https://ci/", "BRANCH_NAME", "PR-24", "CHANGE_ID", "24",
                "CHANGE_BRANCH", "feature/x", "CHANGE_TARGET", "main");
        assertBranch(detect(env), "Jenkins", "CHANGE_BRANCH", "feature/x");
    }

    @Test
    void jenkinsPullRequestWithoutChangeBranchIgnoresPrName() {
        var env = Map.of("JENKINS_URL", "https://ci/", "BRANCH_NAME", "PR-24", "CHANGE_ID", "24");
        assertThat(detect(env)).isNull();
    }

    @Test
    void jenkinsTag() {
        var env = Map.of("JENKINS_URL", "https://ci/", "BRANCH_NAME", "v1.2.3", "TAG_NAME", "v1.2.3");
        assertTag(detect(env), "TAG_NAME", "v1.2.3");
    }

    @Test
    void jenkinsGitPluginLocalBranch() {
        var env = Map.of("JENKINS_HOME", "/var/jenkins", "GIT_LOCAL_BRANCH", "main", "GIT_BRANCH", "origin/main");
        assertBranch(detect(env), "Jenkins", "GIT_LOCAL_BRANCH", "main");
    }

    @Test
    void jenkinsGitPluginStripsRemote() {
        var env = Map.of("JENKINS_URL", "https://ci/", "GIT_LOCAL_BRANCH", "detached", "GIT_BRANCH", "upstream/feature/x");
        assertBranch(detect(env), "Jenkins", "GIT_BRANCH", "feature/x");
    }

    @Test
    void jenkinsGitPluginKeepsBranchThatDoesNotStartWithRemote() {
        var env = Map.of("JENKINS_URL", "https://ci/", "GIT_BRANCH", "feature/x");
        assertBranch(detect(env), "Jenkins", "GIT_BRANCH", "feature/x");
    }

    @Test
    void circleCiBranch() {
        var env = Map.of("CIRCLECI", "true", "CIRCLE_BRANCH", "feature/x");
        assertBranch(detect(env), "CircleCI", "CIRCLE_BRANCH", "feature/x");
    }

    @Test
    void circleCiTag() {
        var env = Map.of("CIRCLECI", "true", "CIRCLE_TAG", "v1.2.3");
        assertTag(detect(env), "CIRCLE_TAG", "v1.2.3");
    }

    @Test
    void bitbucketBranch() {
        var env = Map.of("CI", "true", "BITBUCKET_BUILD_NUMBER", "42", "BITBUCKET_BRANCH", "feature/x");
        assertBranch(detect(env), "Bitbucket Pipelines", "BITBUCKET_BRANCH", "feature/x");
    }

    @Test
    void bitbucketPullRequestUsesSourceBranch() {
        var env = Map.of("BITBUCKET_BUILD_NUMBER", "42", "BITBUCKET_BRANCH", "feature/x",
                "BITBUCKET_PR_ID", "7", "BITBUCKET_PR_DESTINATION_BRANCH", "main");
        assertBranch(detect(env), "Bitbucket Pipelines", "BITBUCKET_BRANCH", "feature/x");
    }

    @Test
    void bitbucketTag() {
        var env = Map.of("BITBUCKET_BUILD_NUMBER", "42", "BITBUCKET_TAG", "v1.2.3");
        assertTag(detect(env), "BITBUCKET_TAG", "v1.2.3");
    }

    @Test
    void azureBranchKeepsFullPath() {
        var env = Map.of("TF_BUILD", "True", "BUILD_SOURCEBRANCH", "refs/heads/feature/tools",
                "BUILD_SOURCEBRANCHNAME", "tools");
        assertBranch(detect(env), "Azure Pipelines", "BUILD_SOURCEBRANCH", "feature/tools");
    }

    @Test
    void azurePullRequestUsesSourceBranch() {
        var env = Map.of("BUILD_BUILDID", "100", "BUILD_SOURCEBRANCH", "refs/pull/1/merge",
                "SYSTEM_PULLREQUEST_SOURCEBRANCH", "refs/heads/users/raisa/new-feature",
                "SYSTEM_PULLREQUEST_TARGETBRANCH", "refs/heads/main");
        assertBranch(detect(env), "Azure Pipelines", "SYSTEM_PULLREQUEST_SOURCEBRANCH", "users/raisa/new-feature");
    }

    @Test
    void azurePullRequestRefIsNotBranch() {
        var env = Map.of("TF_BUILD", "True", "BUILD_SOURCEBRANCH", "refs/pull/1/merge");
        assertThat(detect(env)).isNull();
    }

    @Test
    void azureTag() {
        var env = Map.of("TF_BUILD", "True", "BUILD_SOURCEBRANCH", "refs/tags/v1.2.3", "BUILD_SOURCEBRANCHNAME", "v1.2.3");
        assertTag(detect(env), "BUILD_SOURCEBRANCH", "v1.2.3");
    }

    @Test
    void travisPush() {
        var env = Map.of("TRAVIS", "true", "TRAVIS_BRANCH", "feature/x", "TRAVIS_PULL_REQUEST", "false");
        assertBranch(detect(env), "Travis CI", "TRAVIS_BRANCH", "feature/x");
    }

    @Test
    void travisPullRequestUsesSourceBranch() {
        var env = Map.of("TRAVIS", "true", "TRAVIS_BRANCH", "main", "TRAVIS_PULL_REQUEST", "5",
                "TRAVIS_PULL_REQUEST_BRANCH", "feature/x");
        assertBranch(detect(env), "Travis CI", "TRAVIS_PULL_REQUEST_BRANCH", "feature/x");
    }

    @Test
    void travisPullRequestNeverUsesTargetBranch() {
        var env = Map.of("TRAVIS", "true", "TRAVIS_BRANCH", "main", "TRAVIS_PULL_REQUEST", "5",
                "TRAVIS_PULL_REQUEST_BRANCH", "");
        assertThat(detect(env)).isNull();
    }

    @Test
    void travisTag() {
        var env = Map.of("TRAVIS", "true", "TRAVIS_BRANCH", "v1.2.3", "TRAVIS_TAG", "v1.2.3");
        assertTag(detect(env), "TRAVIS_TAG", "v1.2.3");
    }

    @Test
    void buildkiteBranch() {
        var env = Map.of("BUILDKITE", "true", "BUILDKITE_BRANCH", "feature/x", "BUILDKITE_PULL_REQUEST", "false");
        assertBranch(detect(env), "Buildkite", "BUILDKITE_BRANCH", "feature/x");
    }

    @Test
    void buildkiteTagWinsOverBranchWithTagName() {
        var env = Map.of("BUILDKITE", "true", "BUILDKITE_BRANCH", "v1.2.3", "BUILDKITE_TAG", "v1.2.3");
        assertTag(detect(env), "BUILDKITE_TAG", "v1.2.3");
    }
}
