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
import static dslynko.testutils.GitUtils.assertNoTagExists;
import static dslynko.testutils.GitUtils.assertTagPointsOnCommit;
import static dslynko.testutils.GitUtils.getLastCommit;
import static dslynko.testutils.GitUtils.initWithLocalOrigin;
import static dslynko.testutils.VerifierUtils.assertTextInLog;
import static dslynko.testutils.VerifierUtils.assertTextNotInLog;
import static dslynko.testutils.VerifierUtils.assertVersionCalculated;
import static dslynko.testutils.VerifierUtils.cleanMvnLog;

class GitverExtensionUniVersionIT {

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
    void shouldHandleMultiModuleProject() throws Exception {
        createMultiModuleProject();

        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");
        var commit1 = getLastCommit(git);

        verifier.addCliArgument("gitver-extension:release");
        verifier.addCliArgument("-Dgitver-extension.releaseLifecycleGoal=compile");
        verifier.execute();
        verifier.verifyErrorFreeLog();

        assertVersionCalculated(verifier, "module-a", "0.1.0");
        assertVersionCalculated(verifier, "module-b", "0.1.0");
        assertVersionCalculated(verifier, "test-project", "0.1.0");

        assertTagPointsOnCommit(git, "test-project-0.1.0", commit1);
        assertNoTagExists(git, "module-a-0.1.0");
        assertNoTagExists(git, "module-b-0.1.0");
        assertTextInLog(verifier, "(default-compile)");
        assertTextNotInLog(verifier, "(default-jar)");

        updateConfigWithModuleARoot();
        Files.writeString(new File(testProjectDir, "test.txt").toPath(), "new content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Root change");
        var commit2 = getLastCommit(git);

        cleanMvnLog(verifier);
        verifier.execute();
        verifier.verifyErrorFreeLog();

        assertVersionCalculated(verifier, "module-a", "0.1.0");
        assertVersionCalculated(verifier, "module-b", "0.1.0");
        assertVersionCalculated(verifier, "test-project", "0.1.0");

        assertTagPointsOnCommit(git, "module-a-0.1.0", commit2);
        assertNoTagExists(git, "module-b-0.1.0");

        Files.writeString(new File(testProjectDir, "module-a/test.txt").toPath(), "new content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Module A change");
        var commit3 = getLastCommit(git);

        cleanMvnLog(verifier);
        verifier.execute();
        verifier.verifyErrorFreeLog();

        assertVersionCalculated(verifier, "module-a", "0.2.0");
        assertVersionCalculated(verifier, "module-b", "0.2.0");
        assertVersionCalculated(verifier, "test-project", "0.2.0");

        assertTagPointsOnCommit(git, "module-a-0.2.0", commit3);
        assertNoTagExists(git, "module-b-0.2.0");
        assertNoTagExists(git, "test-project-0.2.0");
    }

    @Test
    void shouldCalculateVersionInGitWorktree() throws Exception {
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");
        git.execute("tag", "-a", "test-project-1.0.0", "-m", "Release 1.0.0");

        // ветку одного и того же имени нельзя checkout-ить в двух worktree, поэтому берём вторую из <branch pattern="master|main">
        var currentBranch = git.executeAndGetOutput("symbolic-ref", "--short", "HEAD");
        var worktreeBranch = "main".equals(currentBranch) ? "master" : "main";

        var worktreeDir = new File(testProjectDir, "worktree");
        assertThat(git.execute("worktree", "add", worktreeDir.getAbsolutePath(), "-b", worktreeBranch)).isZero();
        assertThat(new File(worktreeDir, ".git")).isFile();

        var worktreeGit = new Git(worktreeDir);
        assertThat(worktreeGit.getRoot()).isEqualTo(worktreeDir);

        Files.writeString(new File(worktreeDir, "feature.txt").toPath(), "feature content");
        worktreeGit.execute("add", ".");
        worktreeGit.execute("commit", "-m", "Add feature in worktree");
        var worktreeCommit = getLastCommit(worktreeGit);

        var worktreeVerifier = new Verifier(worktreeDir.getAbsolutePath());
        try {
            worktreeVerifier.setAutoclean(false);
            worktreeVerifier.setForkJvm(true);
            worktreeVerifier.addCliArgument("gitver-extension:release");
            worktreeVerifier.addCliArgument("-Dgitver-extension.releaseLifecycleGoal=compile");
            worktreeVerifier.execute();
            worktreeVerifier.verifyErrorFreeLog();

            assertVersionCalculated(worktreeVerifier, "test-project", "1.1.0");
            assertTagPointsOnCommit(worktreeGit, "test-project-1.1.0", worktreeCommit);
        } finally {
            cleanMvnLog(worktreeVerifier);
        }
    }

    @Test
    void gitverAliasResolvesVersion() throws Exception {
        insertRevisionPlaceholder();
        writeUserProperties();
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial");
        verifier.addCliArgument("validate");
        verifier.execute();
        verifier.verifyErrorFreeLog();
        assertTextInLog(verifier, "Building test-project 0.1.0");
        assertThat(testProjectDir.toPath().resolve(".gitver-pom.xml")).doesNotExist();
    }

    @Test
    void revisionPropertyOverridesGitver() throws Exception {
        insertRevisionPlaceholder();
        writeUserProperties();
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial");
        verifier.addCliArgument("validate");
        verifier.addCliArguments("-Drevision=8.0.0");
        verifier.execute();
        verifier.verifyErrorFreeLog();
        assertTextInLog(verifier, "Building test-project 8.0.0");
        assertThat(testProjectDir.toPath().resolve(".gitver-pom.xml")).doesNotExist();
    }

    @Test
    void shouldTagRootWithRevisionExpression() throws Exception {
        releaseMultiModuleProjectWithRevision();

        assertTextInLog(verifier, "Building test-project 0.1.0");
        assertTextInLog(verifier, "Building module-a 0.1.0");
        assertThat(git.executeAndGetOutput("tag", "--list")).isEqualTo("test-project-0.1.0");
    }

    @Test
    void shouldInheritAndTagOverriddenRevision() throws Exception {
        releaseMultiModuleProjectWithRevision("-Drevision=8.0.0");

        assertTextInLog(verifier, "Building test-project 8.0.0");
        assertTextInLog(verifier, "Building module-a 8.0.0");
        assertTextInLog(verifier, "Building module-b 8.0.0");
        assertThat(git.executeAndGetOutput("tag", "--list")).isEqualTo("test-project-8.0.0");
    }

    @Test
    void shouldTagCalculatedVersionWhenRevisionOmitsPatch() throws Exception {
        var config = testProjectDir.toPath().resolve(".mvn/gitver.xml");
        Files.writeString(config, Files.readString(config)
                .replace("MINOR", "PATCH")
                .replace("<versionFormat>${version}<", "<versionFormat>${version.major}.${version.minor}<"));

        releaseMultiModuleProjectWithRevision();

        assertTextInLog(verifier, "Building test-project 0.0");
        assertThat(git.executeAndGetOutput("tag", "--list")).isEqualTo("test-project-0.0.1");
    }

    private void releaseMultiModuleProjectWithRevision(String... arguments) throws Exception {
        createMultiModuleProject();
        insertRevisionPlaceholder();
        writeUserProperties();
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial");
        verifier.addCliArguments("gitver-extension:release", "-Dgitver-extension.releaseLifecycleGoal=compile");
        verifier.addCliArguments(arguments);
        verifier.execute();
        verifier.verifyErrorFreeLog();
    }

    private void insertRevisionPlaceholder() throws Exception {
        Path pom = testProjectDir.toPath().resolve("pom.xml");
        String content = Files.readString(pom);
        Files.writeString(pom, content.replace(
                "<artifactId>test-project</artifactId>",
                "<artifactId>test-project</artifactId>\n    <version>${revision}</version>"));
    }

    private void writeUserProperties() throws Exception {
        Files.writeString(
                testProjectDir.toPath().resolve(".mvn").resolve("maven-user.properties"),
                "revision=${gitver.version}");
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
                    <uniVersion/>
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

    private void updateConfigWithModuleARoot() throws IOException {
        File mvnDir = new File(testProjectDir, ".mvn");
        String gitverConfig = """
                <config>
                    <branch pattern="master|main">
                        <strategy>MINOR</strategy>
                        <snapshotSuffix/>
                        <tagFormat>${artifactId}-${version}</tagFormat>
                    </branch>
                    <uniVersion/>
                    <uniVersionRoot>dslynko.test:module-a</uniVersionRoot>
                    <tagMessage>Release ${version}</tagMessage>
                    <versionFormat>${version}</versionFormat>
                    <excludePaths>nonexistent</excludePaths>
                </config>
                """;
        Files.writeString(new File(mvnDir, "gitver.xml").toPath(), gitverConfig);
    }
}
