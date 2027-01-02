# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.
See `README.md` for configuration, placeholders, and user-facing behaviour.

## Commands

Requires JDK 17+ and Maven 3.9.12. `./mvn17.sh` (`.\mvn17.ps1` on Windows) finds a suitable JDK in `PATH`
and passes its arguments to `mvn`.

```bash
# Everything: unit tests and Maven 3 integration tests
./mvn17.sh clean install

# The same plus Maven 4 integration tests, which are skipped without maven4.home
./mvn17.sh clean install -Dmaven4.home=/path/to/apache-maven-4.0.0-rc-6

# One adapter with the core
./mvn17.sh -pl gitver-extension-maven3 -am verify

# One unit test class
./mvn17.sh -pl gitver-core test -Dtest=GitTest

# One integration test class
./mvn17.sh -pl gitver-extension-maven3 -am verify -Dit.test=GitverExtensionUniVersionIT
```

## Architecture

| Module | Role |
|---|---|
| `gitver-core` | Calculates versions from Git and the module graph, reads `.mvn/gitver.xml`, checks and tags releases. Must not depend on Maven: Enforcer fails the build on `org.apache.maven*` |
| `gitver-extension-maven3` | Adapter on `ModelProcessor`. Writes `.gitver-pom.xml` next to each `pom.xml`, and `GitverEventSpy` makes it the active POM |
| `gitver-extension-maven4` | Adapter on `ModelTransformer`. Sets missing versions in memory, publishes `gitver.*.version` user properties, and writes no files |
| `vscode` | Separate VS Code extension that is not part of the Maven build |

How a version is calculated:

1. `GitverEventSpy` expands `gitver-extension:release` into `prerelease-checks clean verify tag`.
2. The adapter's `GitverVersioning` reads the config, and `GitverMavenModulesTraverser` turns POMs into `GitverModule`
   objects: coordinates, path, and dependencies between modules.
3. `GitverSeparateModuleVersionProcessor` or, with `<uniVersion/>`, `GitverUniModuleVersionProcessor` finds the last
   release tag and the last commit of each module, then applies `IncrementStrategy`. A module's version also grows when
   a module it depends on changes.
4. On `ProjectStarted`, `GitverEventSpy` puts the results into the `MavenProject` context, where the Mojos read them.

The adapters have classes with the same names and packages, but they are separate copies for different Maven APIs.
When you fix one, check whether the other needs the same change. Code that does not need the Maven API belongs in the core.

## Rules that are easy to break

- **Mojos cannot inject extension classes.** The plugin runs in another classloader and would get an empty instance.
  Pass data through `GitverContext` keys, using JDK types only. A missing value is an error, not permission to proceed.
- **A tag always carries the version the module was built with**, including a literal version, `${revision}`,
  or `-Drevision`.
- **On Maven 4, a version declared in the POM or inherited from a local parent belongs to Maven.** GitVer only fills in missing ones.
- **The last release is the newest tag by date, not the highest version.** The version only breaks ties, because Git
  stores tag dates with one-second precision.
- **Compare paths with `Git.isInside`, not `startsWith`**, so that a change in `lib-extra` does not count for `lib`.
- **On Maven 3 without a session (m2e, jdt.ls), `GitverVersioning` outlives checkouts and rebases.** Cached state
  must be reset when HEAD, tags, or POMs change.
- **Release mode is not a user property.** `GitverEventSpy` passes it to `GitverVersioning` directly:
  Maven copies user properties into test JVMs and nested builds, where they would switch on release mode.
- **`TagMojo` tags only after the goal has reached every reactor project.** Maven runs all goals of one project
  before the next, so tagging on the spot would push the root tag before the other modules are built and deployed.
- **Project classes do not extend each other.** `InheritanceTest` enforces this in the adapters.
- Keep `README.md` and `README.ru.md` in sync.

## Tests

- Test version calculation with unit tests: `GitverVersioningTest` in the adapters, or the core tests.
  Add an integration test (`*IT`) only for what needs a real Maven: releases, tags, POM replacement, coordinate inference.
- Integration tests run Maven inside the test JVM through `MavenRunner`. It changes system properties, so the tests
  must run sequentially. Do not speed them up with `forkCount` or parallel execution, reduce the number of Maven runs instead.
- For releases in integration tests, pass `-Dgitver-extension.releaseLifecycleGoal=validate` unless the test needs
  a later phase.
- Assert exact values: `isEqualTo`, `hasMessage`, `hasValue`. Do not use `contains`, `hasMessageContaining`,
  `startsWith`, or other partial matches: they pass when the rest of the value is wrong.
- Integration tests use the extension from the local Maven repository. `verify` installs it there before they run,
  but running `failsafe:integration-test` directly tests whatever was installed last.

## Git

- One pull request is one commit. Fold review fixes into it with `git commit --amend`, or `git reset --soft` onto
  the merge base, and update the branch with `git push --force-with-lease`.

## Code Style

- Use regular classes instead of records, even for simple data containers.
- Always use curly braces `{}` for `if`, `else`, `for`, `while`, `do`, `try`, and `catch` bodies — even for single-statement bodies. Never write `if (x) return;` or `if (x) foo = bar;` without braces.
- Always put method bodies, `if`/`else` branches, and loop bodies on a new line — never on the same line as the declaration/condition.
- Always put annotations on a separate line — never on the same line as a field, method, or class declaration.
- In log messages put the unique descriptive part first, then parameters as `key=value` pairs at the end: `log.info("Loading channel receiver={} key={}", receiver, key)`.
- Use `RuntimeException` instead of checked `Exception` — не объявляй `throws Exception` и не кидай `new Exception(...)`. Checked exceptions из сторонних библиотек оборачивай в `RuntimeException`.
- У утилитарных классов (только статические методы) не пиши `final` и пустой приватный конструктор: просто `public class Foo {`.
