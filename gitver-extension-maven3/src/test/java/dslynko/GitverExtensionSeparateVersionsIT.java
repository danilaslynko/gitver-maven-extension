package dslynko;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import dslynko.testutils.MavenRunner;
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
import static dslynko.testutils.MavenAssertions.assertTextInLog;
import static dslynko.testutils.MavenAssertions.assertTextNotInLog;
import static dslynko.testutils.MavenAssertions.assertVersionCalculated;

class GitverExtensionSeparateVersionsIT {

    @TempDir
    Path tempDir;

    private File testProjectDir;
    private Git git;
    private MavenRunner maven;

    @BeforeEach
    void setUp() throws Exception {
        testProjectDir = Files.createDirectory(tempDir.resolve("project")).toFile();

        git = initWithLocalOrigin(testProjectDir, tempDir.resolve("origin.git").toFile());

        createTestProject();

        maven = new MavenRunner(testProjectDir);
    }

    @Test
    void shouldCreateTagDuringRelease() throws Exception {
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");

        git.execute("tag", "-a", "test-project-1.0.0", "-m", "Release 1.0.0");

        Files.writeString(new File(testProjectDir, "feature.txt").toPath(), "feature content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Add feature for release");

        maven.addArguments("gitver-extension:prerelease-checks", "clean", "package", "gitver-extension:tag");
        maven.execute();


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
                        <releaseLifecycleGoal>validate</releaseLifecycleGoal>
                    </branch>
                    <tagMessage>Release ${version}</tagMessage>
                    <releaseLifecycleGoal>no-such-phase</releaseLifecycleGoal>
                </config>
                """;
        Files.writeString(new File(testProjectDir, ".mvn/gitver.xml").toPath(), gitverConfig);

        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");
        git.execute("tag", "-a", "test-project-1.0.5", "-m", "Release 1.0.5");

        Files.writeString(new File(testProjectDir, "feature.txt").toPath(), "feature content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Add feature for release");

        // Фаза берётся из конфига ветки, а не из общего и не verify по умолчанию: тот собрал бы ресурсы
        maven.addArguments("gitver-extension:release");
        maven.execute();

        assertVersionCalculated(maven, "test-project", "1.0");
        assertTextNotInLog(maven, "(default-resources)");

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
            maven.addArguments("gitver-extension:prerelease-checks");
            try {
                maven.execute();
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
            maven.addArguments("gitver-extension:prerelease-checks");
            maven.execute();
        }).hasMessageContaining("Releases are forbidden on this branch");
    }

    @Test
    void shouldHandleMultiModuleProject() throws Exception {
        createMultiModuleProject();

        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");
        var commit1 = getLastCommit(git);

        maven.addArguments("gitver-extension:release");
        maven.execute();

        assertVersionCalculated(maven, "module-a", "0.1.0");
        assertVersionCalculated(maven, "module-b", "0.1.0");
        assertVersionCalculated(maven, "test-project", "0.1.0");

        assertTagPointsOnCommit(git, "module-a-0.1.0", commit1);
        assertTagPointsOnCommit(git, "module-b-0.1.0", commit1);
        assertTagPointsOnCommit(git, "test-project-0.1.0", commit1);

        // Полный цикл по умолчанию проверен первым релизом, для следующих он не нужен
        maven.addArguments("-Dgitver-extension.releaseLifecycleGoal=validate");

        Files.writeString(new File(testProjectDir, "test.txt").toPath(), "new content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Root change");
        var commit2 = getLastCommit(git);

        maven.execute();

        assertVersionCalculated(maven, "module-a", "0.2.0");
        assertVersionCalculated(maven, "module-b", "0.2.0");
        assertVersionCalculated(maven, "test-project", "0.2.0");

        assertTagPointsOnCommit(git, "module-a-0.2.0", commit2);
        assertTagPointsOnCommit(git, "module-b-0.2.0", commit2);
        assertTagPointsOnCommit(git, "test-project-0.2.0", commit2);

        Files.writeString(new File(testProjectDir, "module-a/test.txt").toPath(), "new content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Module A change");
        var commit3 = getLastCommit(git);

        maven.execute();

        assertVersionCalculated(maven, "module-a", "0.3.0");
        assertVersionCalculated(maven, "module-b", "0.3.0");
        assertVersionCalculated(maven, "test-project", "0.2.0");

        assertTagPointsOnCommit(git, "module-a-0.3.0", commit3);
        assertTagPointsOnCommit(git, "module-b-0.3.0", commit3);
        assertTagPointsOnCommit(git, "test-project-0.2.0", commit2);

        Files.writeString(new File(testProjectDir, "module-b/test.txt").toPath(), "new content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Module B change");
        var commit4 = getLastCommit(git);

        maven.execute();

        assertVersionCalculated(maven, "module-a", "0.3.0");
        assertVersionCalculated(maven, "module-b", "0.4.0");
        assertVersionCalculated(maven, "test-project", "0.2.0");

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

        maven.addArguments("validate");
        maven.execute();


        assertTextInLog(maven, "SNAPSHOT");
    }

    private void createTestProject() throws IOException {
        String gitignoreContent = """
                target
                .gitver-pom.xml
                """;
        Files.writeString(new File(testProjectDir, ".gitignore").toPath(), gitignoreContent);

        // Создаем pom.xml
        String pomContent = """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0"
                         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>dslynko.test</groupId>
                    <artifactId>test-project</artifactId>
                    <version>1.0.0</version>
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
                        <artifactId>gitver-extension-maven3</artifactId>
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
                <project xmlns="http://maven.apache.org/POM/4.0.0"
                         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>dslynko.test</groupId>
                    <artifactId>test-project</artifactId>
                    <version>1.0.0</version>
                    <packaging>pom</packaging>

                    <modules>
                        <module>module-a</module>
                        <module>module-b</module>
                    </modules>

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
                <project xmlns="http://maven.apache.org/POM/4.0.0"
                         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
                    <modelVersion>4.0.0</modelVersion>
                    <parent>
                        <groupId>dslynko.test</groupId>
                        <artifactId>test-project</artifactId>
                        <version>1.0.0</version>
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
                <project xmlns="http://maven.apache.org/POM/4.0.0"
                         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
                    <modelVersion>4.0.0</modelVersion>
                    <parent>
                        <groupId>dslynko.test</groupId>
                        <artifactId>test-project</artifactId>
                        <version>1.0.0</version>
                    </parent>
                    <artifactId>module-b</artifactId>
                    <packaging>jar</packaging>
                    <dependencies>
                        <dependency>
                            <groupId>dslynko.test</groupId>
                            <artifactId>module-a</artifactId>
                            <version>${gitver.module-a.version}</version>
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
}
