package dslynko;

import org.apache.maven.shared.verifier.Verifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import dslynko.utils.Git;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static dslynko.testutils.GitUtils.assertTagPointsOnCommit;
import static dslynko.testutils.GitUtils.getLastCommit;
import static dslynko.testutils.GitUtils.initWithLocalOrigin;
import static dslynko.testutils.VerifierUtils.assertTextInLog;
import static dslynko.testutils.VerifierUtils.assertVersionCalculated;
import static dslynko.testutils.VerifierUtils.cleanMvnLog;

class GitverExtensionSeparateVersionsIT {

    @TempDir
    Path tempDir;

    private File testProjectDir;
    private Git git;
    private Verifier verifier;

    @BeforeEach
    void setUp() throws Exception {
        testProjectDir = Files.createDirectory(tempDir.resolve("project")).toFile();

        git = initWithLocalOrigin(testProjectDir, tempDir.resolve("origin.git").toFile());

        createTestProject();

        verifier = new Verifier(testProjectDir.getAbsolutePath());
        verifier.setAutoclean(false);
        verifier.setForkJvm(true);
    }

    @AfterEach
    void tearDown() {
        cleanMvnLog(verifier);
    }

    @Test
    void shouldCalculateVersionFromGitTags() throws Exception {
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");

        git.execute("tag", "-a", "test-project-1.0.0", "-m", "Release 1.0.0");

        Files.writeString(new File(testProjectDir, "new-file.txt").toPath(), "new content");
        git.execute("add", ".");

        verifier.addCliArgument("validate");
        verifier.execute();

        verifier.verifyErrorFreeLog();

        assertVersionCalculated(verifier, "test-project", "1.1.0");

        git.execute("commit", "-m", "Add new feature");

        cleanMvnLog(verifier);
        verifier.addCliArgument("validate");
        verifier.execute();

        verifier.verifyErrorFreeLog();

        assertVersionCalculated(verifier, "test-project", "1.1.0");
    }

    @Test
    void shouldCreateTagDuringRelease() throws Exception {
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");

        git.execute("tag", "-a", "test-project-1.0.0", "-m", "Release 1.0.0");

        Files.writeString(new File(testProjectDir, "feature.txt").toPath(), "feature content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Add feature for release");

        verifier.addCliArguments("gitver-extension:prerelease-checks", "clean", "package", "gitver-extension:tag");
        verifier.execute();

        verifier.verifyErrorFreeLog();

        String tags = git.executeAndGetOutput("tag", "--list");
        assertThat(tags).contains("1.1.0");
    }

    @Test
    void shouldTagCalculatedVersionWhenVersionFormatOmitsPatch() throws Exception {
        // versionFormat не выводит patch, поэтому вычисленную версию нельзя восстановить из версии pom.
        // Тег должен строиться из вычисленной версии, иначе patch теряется и тег уезжает назад
        String gitverConfig = """
                <config>
                    <branch pattern="master|main">
                        <strategy>PATCH</strategy>
                        <snapshotSuffix/>
                        <tagFormat>${artifactId}-${version}</tagFormat>
                        <versionFormat>${version.major}.${version.minor}</versionFormat>
                    </branch>
                    <tagMessage>Release ${version}</tagMessage>
                </config>
                """;
        Files.writeString(new File(testProjectDir, ".mvn/gitver.xml").toPath(), gitverConfig);

        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");
        git.execute("tag", "-a", "test-project-1.0.5", "-m", "Release 1.0.5");

        Files.writeString(new File(testProjectDir, "feature.txt").toPath(), "feature content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Add feature for release");

        verifier.addCliArgument("gitver-extension:release");
        verifier.addCliArgument("-Dgitver-extension.releaseLifecycleGoal=compile");
        verifier.execute();
        verifier.verifyErrorFreeLog();

        assertVersionCalculated(verifier, "test-project", "1.0");

        String tags = git.executeAndGetOutput("tag", "--list");
        assertThat(tags).contains("test-project-1.0.6");
        assertThat(tags).doesNotContain("test-project-1.0.0");
    }

    @Test
    void shouldFailPreReleaseChecksWithUncommittedChanges() throws Exception {
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");

        Files.writeString(new File(testProjectDir, "uncommitted.txt").toPath(), "uncommitted content");
        git.execute("add", "uncommitted.txt");

        assertThatThrownBy(() -> {
            verifier.addCliArgument("gitver-extension:prerelease-checks");
            try {
                verifier.execute();
            } catch (Exception e) {
                throw e;
            }
        }).hasMessageContaining("Repository contains uncommitted changes");
    }

    @Test
    void shouldFailPreReleaseChecksWhenReleaseIsForbidden() throws Exception {
        String gitverConfig = """
                <config>
                    <branch pattern="master|main">
                        <strategy>MINOR</strategy>
                        <snapshotSuffix/>
                        <forbidRelease/>
                    </branch>
                </config>
                """;
        Files.writeString(new File(testProjectDir, ".mvn/gitver.xml").toPath(), gitverConfig);

        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");

        assertThatThrownBy(() -> {
            verifier.addCliArgument("gitver-extension:prerelease-checks");
            verifier.execute();
        }).hasMessageContaining("Releases are forbidden on this branch");
    }

    @Test
    void shouldLeaveFixedModuleVersionAndTagIt() throws Exception {
        createMultiModuleProject();
        var pom = testProjectDir.toPath().resolve("module-a/pom.xml");
        var fixed = Files.readString(pom).replace("<packaging>jar</packaging>",
                "<version>5.6.7</version><packaging>jar</packaging>");
        Files.writeString(pom, fixed);
        // Свойство с версией модуля должно указывать на версию, с которой он собран
        replaceInPom("module-b/pom.xml", "<artifactId>module-a</artifactId>",
                "<artifactId>module-a</artifactId><version>\\${gitver.module-a.version}</version>");
        git.execute("add", ".");
        git.execute("commit", "-m", "Fixed library version");

        verifier.addCliArguments("gitver-extension:release", "-Dgitver-extension.releaseLifecycleGoal=compile");
        verifier.execute();
        verifier.verifyErrorFreeLog();
        assertTextInLog(verifier, "Building module-a 5.6.7");
        assertTextInLog(verifier, "Building module-b 0.1.0");
        assertThat(Files.readString(pom)).isEqualTo(fixed);
        assertThat(git.executeAndGetOutput("tag", "--list", "module-a-*")).isEqualTo("module-a-5.6.7");
        assertTagPointsOnCommit(git, "module-a-5.6.7", getLastCommit(git));
        assertTagPointsOnCommit(git, "module-b-0.1.0", getLastCommit(git));
    }

    @Test
    void shouldHandleMultiModuleProject() throws Exception {
        createMultiModuleProject();

        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");
        var commit1 = getLastCommit(git);

        verifier.addCliArgument("gitver-extension:release");
        verifier.execute();
        verifier.verifyErrorFreeLog();

        assertVersionCalculated(verifier, "module-a", "0.1.0");
        assertVersionCalculated(verifier, "module-b", "0.1.0");
        assertVersionCalculated(verifier, "test-project", "0.1.0");

        assertTagPointsOnCommit(git, "module-a-0.1.0", commit1);
        assertTagPointsOnCommit(git, "module-b-0.1.0", commit1);
        assertTagPointsOnCommit(git, "test-project-0.1.0", commit1);

        // Полный цикл по умолчанию проверен первым релизом, для следующих он не нужен
        verifier.addCliArgument("-Dgitver-extension.releaseLifecycleGoal=compile");

        Files.writeString(new File(testProjectDir, "test.txt").toPath(), "new content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Root change");
        var commit2 = getLastCommit(git);

        cleanMvnLog(verifier);
        verifier.execute();
        verifier.verifyErrorFreeLog();

        assertVersionCalculated(verifier, "module-a", "0.2.0");
        assertVersionCalculated(verifier, "module-b", "0.2.0");
        assertVersionCalculated(verifier, "test-project", "0.2.0");

        assertTagPointsOnCommit(git, "module-a-0.2.0", commit2);
        assertTagPointsOnCommit(git, "module-b-0.2.0", commit2);
        assertTagPointsOnCommit(git, "test-project-0.2.0", commit2);

        Files.writeString(new File(testProjectDir, "module-a/test.txt").toPath(), "new content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Module A change");
        var commit3 = getLastCommit(git);

        cleanMvnLog(verifier);
        verifier.execute();
        verifier.verifyErrorFreeLog();

        assertVersionCalculated(verifier, "module-a", "0.3.0");
        assertVersionCalculated(verifier, "module-b", "0.3.0");
        assertVersionCalculated(verifier, "test-project", "0.2.0");

        assertTagPointsOnCommit(git, "module-a-0.3.0", commit3);
        assertTagPointsOnCommit(git, "module-b-0.3.0", commit3);
        assertTagPointsOnCommit(git, "test-project-0.2.0", commit2);

        Files.writeString(new File(testProjectDir, "module-b/test.txt").toPath(), "new content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Module B change");
        var commit4 = getLastCommit(git);

        cleanMvnLog(verifier);
        verifier.execute();
        verifier.verifyErrorFreeLog();

        assertVersionCalculated(verifier, "module-a", "0.3.0");
        assertVersionCalculated(verifier, "module-b", "0.4.0");
        assertVersionCalculated(verifier, "test-project", "0.2.0");

        assertTagPointsOnCommit(git, "module-a-0.3.0", commit3);
        assertTagPointsOnCommit(git, "module-b-0.4.0", commit4);
        assertTagPointsOnCommit(git, "test-project-0.2.0", commit2);
    }

    @Test
    void shouldRespectBranchConfiguration() throws Exception {
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");

        git.execute("tag", "-a", "test-project-1.0.0", "-m", "Release 1.0.0");

        git.execute("checkout", "-b", "feature/new-feature");

        updateConfigForFeatureBranch();

        Files.writeString(new File(testProjectDir, "feature.txt").toPath(), "feature content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Add feature");

        verifier.addCliArgument("validate");
        verifier.execute();

        verifier.verifyErrorFreeLog();

        assertTextInLog(verifier, "SNAPSHOT");
    }

    @Test
    void shouldGenerateBuildMetadata() throws Exception {
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");

        git.execute("tag", "-a", "test-project-1.0.0", "-m", "Release 1.0.0");

        updateConfigWithBuildMetadata();
        Files.writeString(new File(testProjectDir, "metadata-test.txt").toPath(), "test content");
        git.execute("add", ".");

        verifier.addCliArgument("validate");
        verifier.execute();
        verifier.verifyErrorFreeLog();
        assertTextInLog(verifier, "1.1.0-SNAPSHOT+alpha.0.null");

        git.execute("commit", "-m", "Add metadata test");

        verifier.addCliArgument("validate");
        verifier.execute();
        verifier.verifyErrorFreeLog();
        assertTextInLog(verifier, "1.1.0-SNAPSHOT+alpha.");
    }

    @Test
    void shouldVersionDiscoveredSubprojectsIndependently() throws Exception {
        createMultiModuleProject();
        replaceInPom("pom.xml", "(?s)<subprojects>.*</subprojects>", "");

        assertModulesVersionedIndependently();
    }

    @Test
    void shouldFailToTagVersionThatDoesNotFitTagFormat() throws Exception {
        replaceInPom("pom.xml", "<packaging>jar</packaging>", "<version>5.6.7.Final</version><packaging>jar</packaging>");
        replaceInPom(".mvn/gitver.xml", "<tagFormat>.*</tagFormat>",
                "<tagFormat>\\${artifactId}-\\${version.major}.\\${version.minor}</tagFormat>");
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");

        verifier.addCliArgument("gitver-extension:tag");
        assertThatThrownBy(() -> verifier.execute())
                .hasMessageContaining("Version 5.6.7.Final of dslynko.test:test-project does not fit <tagFormat>");
        assertThat(git.executeAndGetOutput("tag", "--list")).isEmpty();
    }

    @Test
    void shouldTagEveryModuleWithInheritedRevision() throws Exception {
        createMultiModuleProject();
        replaceInPom("pom.xml", "<packaging>pom</packaging>", "<version>\\${revision}</version><packaging>pom</packaging>");
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");

        verifier.addCliArguments("gitver-extension:release", "-Dgitver-extension.releaseLifecycleGoal=compile",
                "-Drevision=8.0.0");
        verifier.execute();
        verifier.verifyErrorFreeLog();

        assertThat(git.executeAndGetOutput("tag", "--list").lines())
                .containsExactlyInAnyOrder("test-project-8.0.0", "module-a-8.0.0", "module-b-8.0.0");
    }

    @Test
    void shouldTagModulesWithTheirOwnVersionExpressions() throws Exception {
        createMultiModuleProject();
        for (var module : new String[]{"module-a", "module-b"}) {
            replaceInPom(module + "/pom.xml", "<packaging>jar</packaging>",
                    "<version>\\${gitver." + module + ".version}</version><packaging>jar</packaging>");
        }
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");
        git.execute("tag", "-a", "module-a-3.0.0", "-m", "Release");
        Files.writeString(new File(testProjectDir, "module-a/test.txt").toPath(), "new content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Module A change");

        verifier.addCliArguments("gitver-extension:release", "-Dgitver-extension.releaseLifecycleGoal=compile");
        verifier.execute();
        verifier.verifyErrorFreeLog();

        assertThat(git.executeAndGetOutput("tag", "--list").lines())
                .containsExactlyInAnyOrder("test-project-0.1.0", "module-a-3.0.0", "module-a-3.1.0", "module-b-0.1.0");
    }

    @Test
    void shouldVersionProjectOutsideOfRootReactor() throws Exception {
        createMultiModuleProject();
        var demo = Files.createDirectories(testProjectDir.toPath().resolve("samples/demo"));
        Files.writeString(demo.resolve("pom.xml"), """
                <project xmlns="http://maven.apache.org/POM/4.1.0">
                    <modelVersion>4.1.0</modelVersion>
                    <groupId>dslynko.test</groupId>
                    <artifactId>demo</artifactId>
                    <packaging>pom</packaging>
                </project>
                """);
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");
        git.execute("tag", "-a", "demo-2.0.0", "-m", "Release");

        verifier.addCliArguments("-f", "samples/demo/pom.xml", "validate");
        verifier.execute();
        verifier.verifyErrorFreeLog();

        assertTextInLog(verifier, "Building demo 2.0.0");
    }

    @Test
    void shouldInferCoordinatesOfEmptyParent() throws Exception {
        createMultiModuleProject();
        replaceInPom("module-a/pom.xml", "(?s)<parent>.*</parent>", "<parent/>");
        replaceInPom("module-b/pom.xml", "(?s)<parent>.*</parent>", "<parent/>");

        assertModulesVersionedIndependently();
    }

    @Test
    void shouldInferParentCoordinatesFromRelativePath() throws Exception {
        createMultiModuleProject();
        var parent = "<parent><relativePath>..</relativePath></parent>";
        replaceInPom("module-a/pom.xml", "(?s)<parent>.*</parent>", parent);
        replaceInPom("module-b/pom.xml", "(?s)<parent>.*</parent>", parent);

        assertModulesVersionedIndependently();
    }

    @Test
    void shouldFollowDependencyWithProjectGroupId() throws Exception {
        createMultiModuleProject();
        // Для groupId с выражением Maven не подставляет версию сам
        replaceInPom("module-b/pom.xml", "(<dependency>\\s*)<groupId>.*?</groupId>",
                "$1<groupId>\\${project.groupId}</groupId><version>\\${gitver.module-a.version}</version>");

        assertModulesVersionedIndependently();
    }

    @Test
    void shouldInferGroupIdOfReactorDependency() throws Exception {
        createMultiModuleProject();
        replaceInPom("module-b/pom.xml", "(?s)(<dependency>\\s*)<groupId>.*?</groupId>", "$1");

        assertModulesVersionedIndependently();
    }

    /**
     * Меняется только module-a, поэтому растут его версия и версия зависимого module-b, а корень остаётся на месте.
     */
    private void assertModulesVersionedIndependently() throws Exception {
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");
        git.execute("tag", "-a", "test-project-1.0.0", "-m", "Release");
        git.execute("tag", "-a", "module-a-3.0.0", "-m", "Release");
        git.execute("tag", "-a", "module-b-5.0.0", "-m", "Release");
        Files.writeString(new File(testProjectDir, "module-a/test.txt").toPath(), "new content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Module A change");
        var commit = getLastCommit(git);

        verifier.addCliArguments("gitver-extension:release", "-Dgitver-extension.releaseLifecycleGoal=compile");
        verifier.execute();
        verifier.verifyErrorFreeLog();

        assertVersionCalculated(verifier, "test-project", "1.0.0");
        assertVersionCalculated(verifier, "module-a", "3.1.0");
        assertVersionCalculated(verifier, "module-b", "5.1.0");
        assertTagPointsOnCommit(git, "module-a-3.1.0", commit);
        assertTagPointsOnCommit(git, "module-b-5.1.0", commit);
    }

    private void replaceInPom(String path, String regex, String replacement) throws IOException {
        var pom = testProjectDir.toPath().resolve(path);
        var original = Files.readString(pom);
        var changed = original.replaceFirst(regex, replacement);
        assertThat(changed).isNotEqualTo(original);
        Files.writeString(pom, changed);
    }

    private void createTestProject() throws IOException {
        String gitignoreContent = """
                target
                log.txt
                .gitver-pom.xml
                """;
        Files.writeString(new File(testProjectDir, ".gitignore").toPath(), gitignoreContent);

        // Создаем pom.xml
        String pomContent = """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.1.0"
                         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                         xsi:schemaLocation="http://maven.apache.org/POM/4.1.0 http://maven.apache.org/xsd/maven-4.1.0.xsd">
                    <modelVersion>4.1.0</modelVersion>
                    <groupId>dslynko.test</groupId>
                    <artifactId>test-project</artifactId>
                    <packaging>jar</packaging>

                    <properties>
                        <maven.compiler.source>21</maven.compiler.source>
                        <maven.compiler.target>21</maven.compiler.target>
                        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
                    </properties>
                </project>
                """;
        Files.writeString(new File(testProjectDir, "pom.xml").toPath(), pomContent);

        File mvnDir = new File(testProjectDir, ".mvn");
        mvnDir.mkdirs();

        String extensionsContent = """
                <extensions xmlns="http://maven.apache.org/EXTENSIONS/1.0.0"
                           xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                           xsi:schemaLocation="http://maven.apache.org/EXTENSIONS/1.0.0
                           http://maven.apache.org/xsd/core-extensions-1.0.0.xsd">
                    <extension>
                        <groupId>%s</groupId>
                        <artifactId>gitver-extension-maven4</artifactId>
                        <version>%s</version>
                    </extension>
                </extensions>
                """.formatted(GitverExtensionInfo.projectGroupId(),
                        GitverExtensionInfo.projectVersion());
        Files.writeString(new File(mvnDir, "extensions.xml").toPath(), extensionsContent);

        String gitverConfig = """
                <config>
                    <branch pattern="master|main">
                        <strategy>MINOR</strategy>
                        <snapshotSuffix/>
                        <tagFormat>${artifactId}-${version}</tagFormat>
                    </branch>
                    <tagMessage>Release ${version}</tagMessage>
                    <versionFormat>${version}</versionFormat>
                </config>
                """;
        Files.writeString(new File(mvnDir, "gitver.xml").toPath(), gitverConfig);

        File srcDir = new File(testProjectDir, "src/main/java");
        srcDir.mkdirs();

        Files.writeString(new File(srcDir, "TestClass.java").toPath(), """
                public class TestClass {
                    public static void main(String[] args) {
                        System.out.println("Hello, World!");
                    }
                }
                """);
    }

    private void createMultiModuleProject() throws IOException {
        String rootPomContent = """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.1.0"
                         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                         xsi:schemaLocation="http://maven.apache.org/POM/4.1.0 http://maven.apache.org/xsd/maven-4.1.0.xsd">
                    <modelVersion>4.1.0</modelVersion>
                    <groupId>dslynko.test</groupId>
                    <artifactId>test-project</artifactId>
                    <packaging>pom</packaging>

                    <subprojects>
                        <subproject>module-a</subproject>
                        <subproject>module-b</subproject>
                    </subprojects>

                    <properties>
                        <maven.compiler.source>21</maven.compiler.source>
                        <maven.compiler.target>21</maven.compiler.target>
                        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
                    </properties>
                </project>
                """;
        Files.writeString(new File(testProjectDir, "pom.xml").toPath(), rootPomContent);

        File moduleADir = new File(testProjectDir, "module-a");
        moduleADir.mkdirs();
        String moduleAPom = """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.1.0"
                         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                         xsi:schemaLocation="http://maven.apache.org/POM/4.1.0 http://maven.apache.org/xsd/maven-4.1.0.xsd">
                    <modelVersion>4.1.0</modelVersion>
                    <parent>
                        <groupId>dslynko.test</groupId>
                        <artifactId>test-project</artifactId>
                    </parent>
                    <artifactId>module-a</artifactId>
                    <packaging>jar</packaging>
                </project>
                """;
        Files.writeString(new File(moduleADir, "pom.xml").toPath(), moduleAPom);

        File moduleBDir = new File(testProjectDir, "module-b");
        moduleBDir.mkdirs();
        String moduleBPom = """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.1.0"
                         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                         xsi:schemaLocation="http://maven.apache.org/POM/4.1.0 http://maven.apache.org/xsd/maven-4.1.0.xsd">
                    <modelVersion>4.1.0</modelVersion>
                    <parent>
                        <groupId>dslynko.test</groupId>
                        <artifactId>test-project</artifactId>
                    </parent>
                    <artifactId>module-b</artifactId>
                    <packaging>jar</packaging>
                    <dependencies>
                        <dependency>
                            <groupId>dslynko.test</groupId>
                            <artifactId>module-a</artifactId>
                        </dependency>
                    </dependencies>
                </project>
                """;
        Files.writeString(new File(moduleBDir, "pom.xml").toPath(), moduleBPom);
    }

    private void updateConfigForFeatureBranch() throws IOException {
        File mvnDir = new File(testProjectDir, ".mvn");
        String gitverConfig = """
                <config>
                    <branch pattern="master|main">
                        <strategy>MINOR</strategy>
                        <snapshotSuffix/>
                        <tagFormat>${artifactId}-${version}</tagFormat>
                    </branch>
                    <branch pattern="feature/.*">
                        <strategy>PATCH</strategy>
                        <snapshotSuffix>SNAPSHOT</snapshotSuffix>
                        <tagFormat>${artifactId}-${version}</tagFormat>
                    </branch>
                    <tagMessage>Release ${version}</tagMessage>
                    <versionFormat>${version}</versionFormat>
                </config>
                """;
        Files.writeString(new File(mvnDir, "gitver.xml").toPath(), gitverConfig);
    }

    private void updateConfigWithBuildMetadata() throws IOException {
        File mvnDir = new File(testProjectDir, ".mvn");
        String gitverConfig = """
                <config>
                    <branch pattern=".*">
                        <strategy>MINOR</strategy>
                        <snapshotSuffix>SNAPSHOT</snapshotSuffix>
                        <tagFormat>${artifactId}-${version}</tagFormat>
                        <buildMetaFormat>alpha.${git.commit.timestamp}.${git.commit.hash.short}</buildMetaFormat>
                    </branch>
                    <tagMessage>Release ${version}</tagMessage>
                    <versionFormat>${version}</versionFormat>
                </config>
                """;
        Files.writeString(new File(mvnDir, "gitver.xml").toPath(), gitverConfig);
    }
}
