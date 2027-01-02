# GitVer extension

**English** · [Русский](README.ru.md)

[![Maven Central](https://img.shields.io/maven-central/v/io.github.danilaslynko/gitver-extension-maven3)](https://central.sonatype.com/artifact/io.github.danilaslynko/gitver-extension-maven3)

GitVer calculates Maven project versions from Git tags before the build starts. You can release a
project without committing version bumps or rewriting `pom.xml` in CI. GitVer supports semantic
versioning, custom tag formats, and multi-module builds with shared or independent versions.

Inspired by [maven-git-versioning-extension](https://github.com/qoomon/maven-git-versioning-extension)
and [axion-release-plugin](https://github.com/allegro/axion-release-plugin).

## Getting started

GitVer 2.x requires JDK 17 or newer and is published to Maven Central. Use the latest version from the badge above.
Choose one artifact for the Maven version that runs your build.

| Maven | Artifact | Tested with |
| --- | --- | --- |
| 3 | `io.github.danilaslynko:gitver-extension-maven3` | 3.9.12 |
| 4 (experimental) | `io.github.danilaslynko:gitver-extension-maven4` | 4.0.0-rc-6 with POM 4.1.0 |

If you are upgrading from 1.x, update the extension coordinates in `.mvn/extensions.xml`.
You can keep your existing `.mvn/gitver.xml` and short goal names.

### Register the extension

Create a `.mvn` directory in the root of your project and save the following as `.mvn/extensions.xml`.
For Maven 4, change the artifact ID to `gitver-extension-maven4`.

```xml
<extensions xmlns="http://maven.apache.org/EXTENSIONS/1.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
            xsi:schemaLocation="http://maven.apache.org/EXTENSIONS/1.0.0 http://maven.apache.org/xsd/core-extensions-1.0.0.xsd">
    <extension>
        <groupId>io.github.danilaslynko</groupId>
        <artifactId>gitver-extension-maven3</artifactId>
        <version>2.1.0</version>
    </extension>
</extensions>
```

For Maven 3, add `.gitver-pom.xml` to your project's `.gitignore`. GitVer generates this file during the build.

### Configure branch rules

Save the following as `.mvn/gitver.xml`. Branch patterns are regular expressions.
Change `master` to `main` if that is your default branch. Each branch you build needs a matching strategy.

```xml
<config>
    <branch pattern="master">
        <strategy>MINOR</strategy>
        <snapshotSuffix/>
        <tagFormat>${artifactId}-${version}</tagFormat>
        <buildMetaFormat>alpha.${git.commit.timestamp}.${git.commit.hash.short}</buildMetaFormat>
    </branch>
    <branch pattern="pre-master/.*">
        <strategy>MINOR</strategy>
    </branch>
    <branch pattern="release/.*">
        <strategy>PATCH</strategy>
        <snapshotSuffix/>
    </branch>
    <branch pattern="pre-release/.*">
        <strategy>PATCH</strategy>
    </branch>

    <tagMessage>ci: release ${version}</tagMessage>
</config>
```

The example increments the minor version on `master` and the patch version on `release/.*`.
Use `MAJOR` for a major version bump. An empty `<snapshotSuffix/>` disables the suffix.
Omitting the setting keeps the default `SNAPSHOT` suffix.

Run `mvn validate` to see the calculated version in the build log.

### Versions in Maven 4

With POM 4.1.0, omit the project's own `<version>` to let GitVer assign it. This works for
the root and individual modules. You can also omit versions for local parents and dependencies
in the same reactor. Maven resolves those during the build. GitVer generates no `.gitver-pom.xml` on Maven 4.

GitVer reads POM 4.1.0 the way Maven 4 does. It accepts `<subprojects>` and the older `<modules>`,
discovers subprojects when neither is present, and infers parent coordinates omitted from `<parent>`.

If you specify a version, including `<version>${revision}</version>`, GitVer leaves it to Maven.
Modules that inherit a version from a local parent keep Maven's inheritance too. GitVer still tags
these modules, using the version they were built with. Keep this in mind when migrating from Maven 3.
To use the calculated version through another property, add an explicit mapping in `.mvn/maven-user.properties`.

```properties
revision=${gitver.version}
api.version=${gitver.api.version}
```

GitVer exposes the calculated root version as `gitver.version` and the calculated module versions
as `gitver.<artifactId>.version` for unique artifact IDs. For a version written without `${...}`,
the property holds that version. GitVer preserves existing user properties.
Maven resolves the expressions, so `-Drevision=8.0.0` takes precedence. GitVer never sets
`revision` or `api.version` on its own.

### Multi-module projects

GitVer exposes each module's calculated version as `gitver.<artifactId>.version` at the start
of the build. Use these properties for internal dependencies in the root POM.

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>com.example</groupId>
            <artifactId>module-1</artifactId>
            <version>${gitver.module-1.version}</version>
        </dependency>
        <dependency>
            <groupId>com.example</groupId>
            <artifactId>module-2</artifactId>
            <version>${gitver.module-2.version}</version>
        </dependency>
    </dependencies>
</dependencyManagement>
```

## Placeholders

### Tag format

Use these placeholders in `<tagFormat>`. Entries marked optional can be absent when GitVer
matches existing tags.

| Placeholder | Value | Optional when matching |
| --- | --- | --- |
| `${artifactId}` | Project artifact ID | |
| `${version}` | Project version | |
| `${version.major}` | Major version | |
| `${version.minor}` | Minor version | |
| `${version.dotminor}` | Minor version with a leading dot, e.g. `.1` | Yes |
| `${version.patch}` | Patch version | |
| `${version.dotpatch}` | Patch version with a leading dot, e.g. `.0` | Yes |
| `${version.prerelease}` | Pre-release identifier, e.g. `SNAPSHOT` | |
| `${version.minusprerelease}` | Pre-release identifier with a leading hyphen, e.g. `-SNAPSHOT` | Yes |
| `${version.build}` | Build metadata, e.g. `alpha.c23f45a` | |
| `${version.plusbuild}` | Build metadata with a leading plus sign, e.g. `+alpha.c23f45a` | Yes |

For `<tagMessage>`, you can also use Maven project properties such as `${project.name}`.

### Build metadata

Use these placeholders in `<buildMetaFormat>`.

| Placeholder | Value |
| --- | --- |
| `${git.commit.timestamp}` | Commit time in milliseconds since the Unix epoch |
| `${git.commit.timestamp.iso}` | ISO commit time with the time zone offset |
| `${git.commit.timestamp.iso.utc}` | ISO commit time in UTC |
| `${git.commit.timestamp.iso.local}` | ISO commit time in the local time zone |
| `${git.commit.hash}` | Full commit hash |
| `${git.commit.hash.short}` | First seven characters of the commit hash |
| `${git.commit.author}` | Commit author |
| `${git.commit.author.email}` | Author's email address |
| `${git.commit.message}` | Commit message |
| `${build.timestamp}` | Build time in seconds since the Unix epoch |
| `${build.timestamp.iso}` | ISO build time with the time zone offset |
| `${build.timestamp.iso.utc}` | ISO build time in UTC |
| `${build.timestamp.iso.local}` | ISO build time in the local time zone |

## Git worktrees

GitVer supports the main checkout and linked worktrees, where `.git` is a file pointing to
the Git directory. It resolves module paths, `<excludePaths>`, and commit searches relative
to the current worktree. Worktrees share tags and have their own branch selection.

```bash
git worktree add ../project-release release-branch
cd ../project-release
mvn gitver-extension:release -Dgitver-extension.releaseLifecycleGoal=deploy
```

For a detached HEAD, specify the branch with `-Dgitver-extension.branch=<branch>`.

## Releases

The `gitver-extension:release` goal enables release mode and runs these steps in order.

1. `gitver-extension:prerelease-checks` checks the branch policy and fails if tracked files
   have uncommitted changes or the repository is a [shallow clone](#shallow-clones-in-ci). Untracked files are ignored.
2. `clean` removes the previous build output.
3. `verify` builds and verifies the project.
4. `gitver-extension:tag` creates an annotated tag using `<tagFormat>` and `<tagMessage>`
   and pushes it to `origin`. If the tag already exists locally, GitVer skips it.

Maven runs all these steps for one module before it moves to the next. GitVer therefore creates the tags
only when `gitver-extension:tag` has reached every module of the reactor. If a module fails, no tags are created.
Release mode is not passed as a user property, so tests and nested Maven builds run as usual.

You can also use the extension's full coordinates with the group ID and version.
To deploy in the same invocation, set the phase to `deploy`. The tags then follow the deployment of the last module,
including plugins that upload the whole reactor at the end, such as `central-publishing-maven-plugin`.

```bash
mvn gitver-extension:release -Dgitver-extension.releaseLifecycleGoal=deploy
```

For CI builds with a detached HEAD, pass the branch whose rules should apply.

```bash
mvn gitver-extension:release -Dgitver-extension.branch=master
```

To stop the build phase at `package` before tagging, override the default `verify` phase.

```bash
mvn gitver-extension:release -Dgitver-extension.releaseLifecycleGoal=package
```

## Shallow clones in CI

GitVer needs the commit history and the tags of the branch it builds. It takes the newest release tag
reachable from HEAD, compares it with the last commit of each module, and counts commits for the
`*_COMMIT_DISTANCE` strategies. Many CI systems clone only the last commits and skip tags by default.

In a shallow clone, GitVer sees only the tags inside the fetched history. A module whose last release tag is
beyond that history looks as if it was never released, and its version starts from `0.1.0`, or `0.0.1` with
`PATCH_COMMIT_DISTANCE`. Commit distances count only the fetched commits. Fetching tags without the history
does not help either, because GitVer cannot tell whether a tag is reachable from HEAD. When the release tags
are inside the fetched history, the versions are correct. With separate versions, this must hold for each module,
including modules that have not changed for a long time.

GitVer logs a warning when the repository is shallow. `gitver-extension:release` fails in such a repository and
`gitver-extension:tag` refuses to create tags. Otherwise a release would publish `0.1.0` and push its tags, which,
as the newest ones, would also become the base for versions in full clones.

Fetch the full history and the tags in your CI.

GitHub Actions: `actions/checkout` fetches one commit and no tags by default. `fetch-depth: 0` fetches all history
for all branches and tags. If a build keeps a limited depth, add `fetch-tags: true`, otherwise it has no tags at all.

```yaml
- uses: actions/checkout@v5
  with:
    fetch-depth: 0
```

GitLab CI: new projects clone 20 commits. Set `GIT_DEPTH` to `0`, or clear the **Git shallow clone** field in
**Settings > CI/CD > General pipelines**.

```yaml
variables:
  GIT_DEPTH: 0
```

Jenkins: disable shallow clone and keep tags in the Git plugin's clone options, either in the job's
**Advanced clone behaviours** or in the pipeline's `checkout` step. Jenkins checks out a detached HEAD,
so pass the branch explicitly.

```groovy
checkout([$class: 'GitSCM',
          branches: [[name: 'master']],
          extensions: [[$class: 'CloneOption', shallow: false, noTags: false, timeout: 30]],
          userRemoteConfigs: [[credentialsId: 'git-credentials', url: 'ssh://git@example.com/project.git']]])
sh 'mvn -Dgitver-extension.branch=master gitver-extension:release'
```

Bitbucket Pipelines: clone the full history.

```yaml
clone:
  depth: full
```

Azure Pipelines: new pipelines may use a shallow fetch of one commit without tags.

```yaml
steps:
- checkout: self
  fetchDepth: 0
  fetchTags: true
```

If the repository is already a shallow clone, fetch the missing history and tags before running Maven.

```bash
if [ "$(git rev-parse --is-shallow-repository)" = "true" ]; then
    git fetch --unshallow --tags
fi
```

## Building GitVer

Use Maven 3.9.12 and JDK 17 or newer to build GitVer itself. Configure Git's `user.name` and `user.email`
so the tests can create commits in temporary repositories. Release tests use a local `origin`.
Integration tests allow only the Git file protocol. The project's own version is defined
in its POM, so the first build requires no previous GitVer installation.

```bash
mvn clean install
```

This installs both extensions and runs the unit tests and Maven 3 integration tests.
To also run the integration suite against Maven 4, pass the absolute path to the unpacked
Maven 4 distribution containing the `bin` directory.

```bash
mvn clean verify -Dmaven4.home=/path/to/apache-maven-4.0.0-rc-6
```

The `verify` build installs the artifacts in the local repository before the integration tests run.

## CI

Every pull request and push to `main` builds the project and runs all tests, including the Maven 4 integration tests.
Trivy reports vulnerabilities to the Security tab and fails the build on critical ones that have a fix.

## Releasing GitVer

GitVer releases itself. Run the **Release** workflow on `main` from the GitHub Actions tab.
The workflow tests and installs the extension built from the same commit, enables it through `.mvn/extensions.xml`,
and deploys the project in release mode. The minor version grows from the last `v*` tag and all modules share
one version. The tag `v<version>` goes to `origin` only after Maven Central publishes the artifacts.
Changes only in `vscode`, `.github`, or the READMEs do not produce a new version.

The workflow needs these repository secrets.

| Secret | Value |
| --- | --- |
| `MAVEN_CENTRAL_USERNAME` | User token name from [central.sonatype.com](https://central.sonatype.com/account) |
| `MAVEN_CENTRAL_PASSWORD` | User token password |
| `GPG_PRIVATE_KEY` | ASCII-armored private key that signs the artifacts |
| `MAVEN_GPG_PASSPHRASE` | Passphrase of that key |
| `RELEASE_DEPLOY_KEY` | Private SSH key of the deploy key with write access. The `main` ruleset lets it push the tags and `.mvn/extensions.xml` |

Changes reach `main` only through pull requests with green `build` and `trivy` checks,
and `release/*` only through pull requests. Neither accepts force pushes or deletion.
New branches must be named `pre-master/*`, `pre-release/*`, or `release/*`.

## Project structure

- `gitver-core` calculates versions from Git history and the module graph, checks release conditions,
  and creates tags. Maven Enforcer prevents direct and transitive dependencies on Maven APIs.
- `gitver-extension-maven3` intercepts POM reads through `ModelProcessor`.
- `gitver-extension-maven4` applies `ModelTransformer.transformFileModel` before validation.

Each adapter reads POMs, passes `GitverModule` descriptions to the core, and applies the calculated versions.
Each has its own event listener, Mojos, and integration tests (`*IT` classes in `src/test/java`).
To verify one adapter and the core together, run the corresponding command.

```bash
mvn -pl gitver-extension-maven3 -am verify
mvn -pl gitver-extension-maven4 -am verify -Dmaven4.home=/path/to/apache-maven-4.0.0-rc-6
```

Use composition between project classes. Only extend classes from external APIs such as
Maven. `InheritanceTest` enforces this rule.

## License

GitVer is licensed under the [Apache License, Version 2.0](LICENSE) starting with version 2.2.0.
