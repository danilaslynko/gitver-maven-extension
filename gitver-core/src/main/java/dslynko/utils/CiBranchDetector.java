package dslynko.utils;

import org.codehaus.plexus.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Определяет ветку по переменным окружения CI, когда HEAD отсоединён. Решает первый CI, чей маркер найден.
 * В PR/MR-сборке берётся ветка-источник, а не целевая. Тег возвращается как тег: ветку по нему не угадываем.
 */
public class CiBranchDetector {

    private static final String REFS_HEADS = "refs/heads/";
    private static final String REFS_TAGS = "refs/tags/";

    /**
     * @param env     переменные окружения
     * @param remotes имена удалённых репозиториев, нужны только для {@code GIT_BRANCH} Jenkins вида {@code origin/main}
     * @return ветка или тег, либо {@code null}, если CI не распознан или не сообщил ветку
     */
    public static CiBranch detect(Map<String, String> env, Supplier<List<String>> remotes) {
        if (isSet(env, "GITHUB_ACTIONS")) {
            return gitHubActions(env);
        }
        if (isSet(env, "GITLAB_CI")) {
            return gitLab(env);
        }
        if (isSet(env, "JENKINS_URL") || isSet(env, "JENKINS_HOME")) {
            return jenkins(env, remotes);
        }
        if (isSet(env, "CIRCLECI")) {
            return simple(env, "CircleCI", "CIRCLE_TAG", "CIRCLE_BRANCH");
        }
        if (isSet(env, "BITBUCKET_BUILD_NUMBER")) {
            return simple(env, "Bitbucket Pipelines", "BITBUCKET_TAG", "BITBUCKET_BRANCH");
        }
        if (isSet(env, "TF_BUILD") || isSet(env, "BUILD_BUILDID")) {
            return azure(env);
        }
        if (isSet(env, "TRAVIS")) {
            return travis(env);
        }
        if (isSet(env, "BUILDKITE")) {
            return simple(env, "Buildkite", "BUILDKITE_TAG", "BUILDKITE_BRANCH");
        }
        return null;
    }

    private static CiBranch gitHubActions(Map<String, String> env) {
        var ci = "GitHub Actions";
        var ref = env.get("GITHUB_REF");
        if (StringUtils.isNotEmpty(ref) && ref.startsWith(REFS_TAGS)) {
            return CiBranch.tag(ci, "GITHUB_REF", ref.substring(REFS_TAGS.length()));
        }
        if (isSet(env, "GITHUB_HEAD_REF")) {
            return CiBranch.branch(ci, "GITHUB_HEAD_REF", stripRefsHeads(env.get("GITHUB_HEAD_REF")));
        }
        if (StringUtils.isNotEmpty(ref) && ref.startsWith(REFS_HEADS)) {
            return CiBranch.branch(ci, "GITHUB_REF", ref.substring(REFS_HEADS.length()));
        }
        return null;
    }

    private static CiBranch gitLab(Map<String, String> env) {
        var ci = "GitLab CI";
        if (isSet(env, "CI_COMMIT_TAG")) {
            return CiBranch.tag(ci, "CI_COMMIT_TAG", env.get("CI_COMMIT_TAG"));
        }
        return firstBranch(env, ci, "CI_COMMIT_BRANCH", "CI_MERGE_REQUEST_SOURCE_BRANCH_NAME",
                "CI_EXTERNAL_PULL_REQUEST_SOURCE_BRANCH_NAME");
    }

    private static CiBranch jenkins(Map<String, String> env, Supplier<List<String>> remotes) {
        var ci = "Jenkins";
        if (isSet(env, "TAG_NAME")) {
            return CiBranch.tag(ci, "TAG_NAME", env.get("TAG_NAME"));
        }
        if (isSet(env, "CHANGE_ID")) {
            // В PR BRANCH_NAME - это PR-24, настоящая ветка только в CHANGE_BRANCH
            return firstBranch(env, ci, "CHANGE_BRANCH");
        }
        var branch = firstBranch(env, ci, "BRANCH_NAME", "GIT_LOCAL_BRANCH");
        if (branch != null && !"detached".equals(branch.getName())) {
            return branch;
        }
        var gitBranch = env.get("GIT_BRANCH");
        if (StringUtils.isEmpty(gitBranch)) {
            return null;
        }
        if (gitBranch.startsWith(REFS_HEADS)) {
            return CiBranch.branch(ci, "GIT_BRANCH", gitBranch.substring(REFS_HEADS.length()));
        }
        for (var remote : remotes.get()) {
            var prefix = remote + "/";
            if (gitBranch.startsWith(prefix)) {
                return CiBranch.branch(ci, "GIT_BRANCH", gitBranch.substring(prefix.length()));
            }
            var remotesPrefix = "refs/remotes/" + prefix;
            if (gitBranch.startsWith(remotesPrefix)) {
                return CiBranch.branch(ci, "GIT_BRANCH", gitBranch.substring(remotesPrefix.length()));
            }
        }
        return CiBranch.branch(ci, "GIT_BRANCH", gitBranch);
    }

    private static CiBranch azure(Map<String, String> env) {
        var ci = "Azure Pipelines";
        var sourceBranch = env.get("BUILD_SOURCEBRANCH");
        if (StringUtils.isNotEmpty(sourceBranch) && sourceBranch.startsWith(REFS_TAGS)) {
            return CiBranch.tag(ci, "BUILD_SOURCEBRANCH", sourceBranch.substring(REFS_TAGS.length()));
        }
        if (isSet(env, "SYSTEM_PULLREQUEST_SOURCEBRANCH")) {
            return CiBranch.branch(ci, "SYSTEM_PULLREQUEST_SOURCEBRANCH",
                    stripRefsHeads(env.get("SYSTEM_PULLREQUEST_SOURCEBRANCH")));
        }
        // BUILD_SOURCEBRANCHNAME не годится: в нём только последний сегмент, feature/tools превращается в tools
        if (StringUtils.isNotEmpty(sourceBranch) && sourceBranch.startsWith(REFS_HEADS)) {
            return CiBranch.branch(ci, "BUILD_SOURCEBRANCH", sourceBranch.substring(REFS_HEADS.length()));
        }
        return null;
    }

    private static CiBranch travis(Map<String, String> env) {
        var ci = "Travis CI";
        if (isSet(env, "TRAVIS_TAG")) {
            return CiBranch.tag(ci, "TRAVIS_TAG", env.get("TRAVIS_TAG"));
        }
        if (isSet(env, "TRAVIS_PULL_REQUEST_BRANCH")) {
            return CiBranch.branch(ci, "TRAVIS_PULL_REQUEST_BRANCH", env.get("TRAVIS_PULL_REQUEST_BRANCH"));
        }
        var pullRequest = env.get("TRAVIS_PULL_REQUEST");
        if (StringUtils.isNotEmpty(pullRequest) && !"false".equals(pullRequest)) {
            // В PR TRAVIS_BRANCH - целевая ветка, а не источник
            return null;
        }
        return firstBranch(env, ci, "TRAVIS_BRANCH");
    }

    /**
     * Тег проверяется первым: в tag-сборке Buildkite кладёт имя тега и в переменную ветки.
     */
    private static CiBranch simple(Map<String, String> env, String ci, String tagVariable, String branchVariable) {
        if (isSet(env, tagVariable)) {
            return CiBranch.tag(ci, tagVariable, env.get(tagVariable));
        }
        return firstBranch(env, ci, branchVariable);
    }

    private static CiBranch firstBranch(Map<String, String> env, String ci, String... variables) {
        for (var variable : variables) {
            if (isSet(env, variable)) {
                return CiBranch.branch(ci, variable, stripRefsHeads(env.get(variable)));
            }
        }
        return null;
    }

    private static boolean isSet(Map<String, String> env, String variable) {
        return StringUtils.isNotBlank(env.get(variable));
    }

    private static String stripRefsHeads(String ref) {
        var trimmed = ref.trim();
        return trimmed.startsWith(REFS_HEADS) ? trimmed.substring(REFS_HEADS.length()) : trimmed;
    }
}
