package dslynko;

import org.apache.maven.project.MavenProject;

/**
 * Ключи для передачи решений расширения в mojo плагина.
 * <p>
 * Расширение и плагин загружаются в разные classloader: mojo работает в realm плагина, где у Sisu
 * своя копия классов расширения и свой реестр компонентов. Поэтому {@code @Inject} или
 * {@code @Component} на {@link GitverVersioning} в mojo вернёт не синглтон расширения с
 * посчитанными версиями, а свежесозданный инстанс с пустыми полями. Общим для обеих realm остаётся
 * {@link MavenProject} (класс maven-core), поэтому данные кладутся в его контекст
 * ({@link MavenProject#setContextValue}). Значения должны быть типов JDK: их грузит общий для обеих
 * realm classloader, тогда как любой класс расширения в realm плагина - это уже другой
 * {@link Class}, и чтение упало бы с {@link ClassCastException}.
 * <p>
 * В контекст кладётся то, что mojo не может вычислить само - результаты расчёта версии. Конфиг сюда
 * не попадает: он читается с диска детерминированно, и дублировать его значило бы завести второй
 * источник правды.
 * <p>
 * Отсутствие значения означает, что расширение не отработало - mojo должен считать это ошибкой,
 * а не разрешением по умолчанию.
 */
public class GitverContext {

    public static final String RELEASE_FORBIDDEN = "gitver.release.forbidden";
    public static final String TAG_NAME = "gitver.tag.name";
    public static final String TAG_MESSAGE = "gitver.tag.message";
    public static final String TAG_COMMIT = "gitver.tag.commit";
    public static final String TAGGABLE = "gitver.taggable";
}
