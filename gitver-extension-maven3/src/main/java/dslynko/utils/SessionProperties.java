package dslynko.utils;

import org.apache.maven.execution.MavenExecutionRequest;
import org.apache.maven.execution.MavenSession;

import java.util.Properties;

/**
 * Сессии нет, когда pom читает не Maven, а встроенный в IDE embedder (m2e в Eclipse и jdtls):
 * он не вызывает {@code afterSessionStart}. Тогда свойства берутся из JVM и окружения - так же,
 * как их собрал бы Maven без {@code -D}.
 */
public class SessionProperties {

    public static Properties getUserProperties(MavenSession session) {
        if (session == null) {
            return new Properties();
        }
        return session.getUserProperties();
    }

    public static Properties getSystemProperties(MavenSession session) {
        if (session == null) {
            return jvmSystemProperties();
        }
        return session.getSystemProperties();
    }

    public static String getProperty(MavenSession session, String property) {
        return ConfigUtils.getProperty(getUserProperties(session), getSystemProperties(session), property);
    }

    public static String getProperty(MavenExecutionRequest request, String property) {
        return ConfigUtils.getProperty(request.getUserProperties(), request.getSystemProperties(), property);
    }

    private static Properties jvmSystemProperties() {
        var props = new Properties();
        props.putAll(System.getProperties());
        System.getenv().forEach((key, value) -> props.setProperty("env." + key, value));
        return props;
    }
}
