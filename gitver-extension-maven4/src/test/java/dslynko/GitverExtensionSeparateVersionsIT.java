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

        maven.addArguments("gitver-extension:release", "-Dgitver-extension.releaseLifecycleGoal=validate");
        maven.execute();
        assertTextInLog(maven, "Building module-a 5.6.7");
        assertTextInLog(maven, "Building module-b 0.1.0");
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

    @Test
    void shouldFailToTagVersionThatDoesNotFitTagFormat() throws Exception {
        replaceInPom("pom.xml", "<packaging>jar</packaging>", "<version>5.6.7.Final</version><packaging>jar</packaging>");
        replaceInPom(".mvn/gitver.xml", "<tagFormat>.*</tagFormat>",
                "<tagFormat>\\${artifactId}-\\${version.major}.\\${version.minor}</tagFormat>");
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");

        maven.addArguments("gitver-extension:tag");
        assertThatThrownBy(() -> maven.execute())
                .hasMessageContaining("Version 5.6.7.Final of dslynko.test:test-project does not fit <tagFormat>");
        assertThat(git.executeAndGetOutput("tag", "--list")).isEmpty();
    }

    @Test
    void shouldTagEveryModuleWithInheritedRevision() throws Exception {
        createMultiModuleProject();
        replaceInPom("pom.xml", "<packaging>pom</packaging>", "<version>\\${revision}</version><packaging>pom</packaging>");
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");

        maven.addArguments("gitver-extension:release", "-Dgitver-extension.releaseLifecycleGoal=validate",
                "-Drevision=8.0.0");
        maven.execute();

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

        maven.addArguments("gitver-extension:release", "-Dgitver-extension.releaseLifecycleGoal=validate");
        maven.execute();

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

        maven.addArguments("-f", "samples/demo/pom.xml", "validate");
        maven.execute();

        assertTextInLog(maven, "Building demo 2.0.0");
    }

    /**
     * Все варианты, где Maven 4 сам находит подпроекты и выводит координаты, в одном реакторе: по отдельности их
     * проверяет {@link GitverVersioningTest}, здесь важно, что Maven собирает и тегирует те же модули.
     */
    @Test
    void shouldVersionModulesWithInferredCoordinates() throws Exception {
        createMultiModuleProject();
        Files.createDirectory(testProjectDir.toPath().resolve("module-c"));
        Files.writeString(testProjectDir.toPath().resolve("module-c/pom.xml"),
                Files.readString(testProjectDir.toPath().resolve("module-b/pom.xml")).replace("module-b", "module-c"));
        replaceInPom("pom.xml", "(?s)<subprojects>.*</subprojects>", "");
        replaceInPom("module-a/pom.xml", "(?s)<parent>.*</parent>", "<parent/>");
        replaceInPom("module-b/pom.xml", "(?s)<parent>.*</parent>", "<parent><relativePath>..</relativePath></parent>");
        replaceInPom("module-b/pom.xml", "(<dependency>\\s*)<groupId>.*?</groupId>", "$1");
        // Для groupId с выражением Maven не подставляет версию сам
        replaceInPom("module-c/pom.xml", "(<dependency>\\s*)<groupId>.*?</groupId>",
                "$1<groupId>\\${project.groupId}</groupId><version>\\${gitver.module-a.version}</version>");
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");
        git.execute("tag", "-a", "test-project-1.0.0", "-m", "Release");
        git.execute("tag", "-a", "module-a-3.0.0", "-m", "Release");
        git.execute("tag", "-a", "module-b-5.0.0", "-m", "Release");
        git.execute("tag", "-a", "module-c-7.0.0", "-m", "Release");
        Files.writeString(new File(testProjectDir, "module-a/test.txt").toPath(), "new content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Module A change");
        var commit = getLastCommit(git);

        maven.addArguments("gitver-extension:release", "-Dgitver-extension.releaseLifecycleGoal=validate");
        maven.execute();

        assertTextInLog(maven, "Building test-project 1.0.0");
        assertTextInLog(maven, "Building module-a 3.1.0");
        assertTextInLog(maven, "Building module-b 5.1.0");
        assertTextInLog(maven, "Building module-c 7.1.0");
        assertTagPointsOnCommit(git, "module-a-3.1.0", commit);
        assertTagPointsOnCommit(git, "module-b-5.1.0", commit);
        assertTagPointsOnCommit(git, "module-c-7.1.0", commit);
    }

    @Test
    void shouldDeployPomsWithCalculatedVersions() throws Exception {
        createMultiModuleProject();
        replaceInPom("pom.xml", "(?s)<subprojects>.*</subprojects>", "");
        Files.createDirectory(testProjectDir.toPath().resolve("bom"));
        Files.writeString(testProjectDir.toPath().resolve("bom/pom.xml"), """
                <project xmlns="http://maven.apache.org/POM/4.1.0">
                    <modelVersion>4.1.0</modelVersion>
                    <parent/>
                    <artifactId>bom</artifactId>
                    <packaging>bom</packaging>
                    <dependencyManagement>
                        <dependencies>
                            <dependency>
                                <groupId>dslynko.test</groupId>
                                <artifactId>module-a</artifactId>
                                <version>${gitver.module-a.version}</version>
                            </dependency>
                        </dependencies>
                    </dependencyManagement>
                </project>
                """);
        git.execute("add", ".");
        git.execute("commit", "-m", "Initial commit");
        for (var tag : new String[]{"test-project-1.0.0", "module-a-3.0.0", "module-b-5.0.0", "bom-7.0.0"}) {
            git.execute("tag", "-a", tag, "-m", "Release");
        }
        Files.writeString(new File(testProjectDir, "module-a/test.txt").toPath(), "new content");
        git.execute("add", ".");
        git.execute("commit", "-m", "Module A change");

        var repository = tempDir.resolve("repository");
        maven.addArguments("deploy", "-Dmaven.install.skip=true",
                "-DaltDeploymentRepository=test::" + repository.toUri());
        maven.execute();

        assertThat(readDeployedPom(repository, "test-project", "1.0.0")).contains("<version>1.0.0</version>");
        assertThat(readDeployedPom(repository, "module-a", "3.1.0"))
                .contains("<version>1.0.0</version>", "<version>3.1.0</version>");
        // Зависимости от module-a в модуле и в BOM публикуются с его новой версией
        assertThat(readDeployedPom(repository, "module-b", "5.1.0"))
                .contains("<version>5.1.0</version>", "<version>3.1.0</version>");
        assertThat(readDeployedPom(repository, "bom", "7.1.0"))
                .contains("<version>7.1.0</version>", "<version>3.1.0</version>");
    }

    private static String readDeployedPom(Path repository, String artifactId, String version) throws IOException {
        var file = "dslynko/test/%s/%s/%s-%s.pom".formatted(artifactId, version, artifactId, version);
        var pom = Files.readString(repository.resolve(file));
        assertThat(pom).contains("<modelVersion>4.0.0</modelVersion>").doesNotContain("${");
        return pom;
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
}
