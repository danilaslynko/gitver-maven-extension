package dslynko.testutils;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

/**
 * Запускает настоящий Maven из {@code maven.home} внутри JVM тестов.
 * <p>
 * Почти всё время короткого запуска Maven уходит на старт JVM и загрузку классов, поэтому ядро Maven
 * загружается один раз. Контейнер, расширение и плагины каждый запуск создаёт заново в своих загрузчиках.
 * Maven меняет системные свойства и потоки, поэтому запускать его параллельно в одной JVM нельзя.
 */
public class MavenRunner {

    private static MavenCore core;

    private final File directory;
    private final List<String> arguments = new ArrayList<>();
    private String log = "";

    public MavenRunner(File directory) {
        this.directory = directory;
    }

    public void addArguments(String... arguments) {
        this.arguments.addAll(List.of(arguments));
    }

    public String getLog() {
        return log;
    }

    /**
     * Аргументы сохраняются между запусками.
     *
     * @throws AssertionError с полным логом, если сборка не удалась
     */
    public void execute() {
        try {
            var logFile = Files.createTempFile("maven", ".log");
            try {
                var allArguments = new ArrayList<>(List.of("--batch-mode", "--errors", "--log-file", logFile.toString()));
                allArguments.addAll(arguments);
                var exitCode = run(allArguments.toArray(String[]::new));
                log = Files.readString(logFile);
                if (exitCode != 0) {
                    throw new AssertionError("Maven failed exitCode=" + exitCode + " arguments=" + arguments + "\n" + log);
                }
            } finally {
                Files.delete(logFile);
            }
        } catch (IOException e) {
            throw new RuntimeException("Unable to read Maven log", e);
        }
    }

    private int run(String[] arguments) {
        synchronized (MavenRunner.class) {
            return runExclusively(arguments);
        }
    }

    private int runExclusively(String[] arguments) {
        var properties = (Properties) System.getProperties().clone();
        var out = System.out;
        var err = System.err;
        var classLoader = Thread.currentThread().getContextClassLoader();
        try {
            System.setProperty("user.dir", directory.getAbsolutePath());
            System.setProperty("maven.multiModuleProjectDirectory", directory.getAbsolutePath());
            if (core == null) {
                core = new MavenCore(new File(System.getProperty("maven.home")));
            }
            return core.run(arguments);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("Unable to run Maven", e);
        } finally {
            System.setOut(out);
            System.setErr(err);
            System.setProperties(properties);
            Thread.currentThread().setContextClassLoader(classLoader);
        }
    }

    /**
     * Ядро Maven, загруженное так же, как это делает скрипт {@code mvn}: через plexus-classworlds и {@code m2.conf}.
     * Классы Maven изолированы от classpath тестов, отсюда рефлексия.
     */
    private static class MavenCore {
        private final Object world;
        private final ClassLoader mainRealm;
        private final Class<?> mainClass;
        private final Set<String> coreRealms;

        MavenCore(File home) throws ReflectiveOperationException {
            // В Maven 3 значение уже записано в m2.conf, в Maven 4 его передаёт скрипт mvn
            System.setProperty("maven.mainClass", "org.apache.maven.cling.MavenCling");
            var bootLoader = new URLClassLoader(getBootJars(home), ClassLoader.getPlatformClassLoader());
            var launcherClass = bootLoader.loadClass("org.codehaus.plexus.classworlds.launcher.Launcher");
            var launcher = launcherClass.getConstructor().newInstance();
            launcherClass.getMethod("setSystemClassLoader", ClassLoader.class).invoke(launcher, bootLoader);
            try (var config = new FileInputStream(new File(home, "bin/m2.conf"))) {
                launcherClass.getMethod("configure", InputStream.class).invoke(launcher, config);
            } catch (IOException e) {
                throw new RuntimeException("Unable to read m2.conf home=" + home, e);
            }
            world = launcherClass.getMethod("getWorld").invoke(launcher);
            mainRealm = (ClassLoader) launcherClass.getMethod("getMainRealm").invoke(launcher);
            mainClass = (Class<?>) launcherClass.getMethod("getMainClass").invoke(launcher);
            coreRealms = getRealmIds();
        }

        int run(String[] arguments) throws ReflectiveOperationException {
            Thread.currentThread().setContextClassLoader(mainRealm);
            try {
                return (int) mainClass.getMethod("main", String[].class, world.getClass()).invoke(null, arguments, world);
            } finally {
                disposeExtensionsAndPlugins();
            }
        }

        private void disposeExtensionsAndPlugins() throws ReflectiveOperationException {
            for (var id : getRealmIds()) {
                if (!coreRealms.contains(id)) {
                    world.getClass().getMethod("disposeRealm", String.class).invoke(world, id);
                }
            }
        }

        private Set<String> getRealmIds() throws ReflectiveOperationException {
            var ids = new HashSet<String>();
            for (var realm : (Collection<?>) world.getClass().getMethod("getRealms").invoke(world)) {
                ids.add((String) realm.getClass().getMethod("getId").invoke(realm));
            }
            return ids;
        }

        private static URL[] getBootJars(File home) {
            var jars = new ArrayList<URL>();
            for (var file : new File(home, "boot").listFiles((dir, name) -> name.endsWith(".jar"))) {
                try {
                    jars.add(file.toURI().toURL());
                } catch (MalformedURLException e) {
                    throw new RuntimeException(e);
                }
            }
            return jars.toArray(URL[]::new);
        }
    }
}
