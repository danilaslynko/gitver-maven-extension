package dslynko.config.xml;

import dslynko.config.Config;
import dslynko.config.IncrementStrategy;
import lombok.extern.slf4j.Slf4j;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Читает {@code gitver.xml} парсером из JDK. Файл читается при каждом запуске Maven, а библиотека
 * для привязки XML к объектам только на свою загрузку тратила больше времени, чем весь остальной расчёт версий.
 * <p>
 * Настройку можно задать и элементом, и атрибутом. Неизвестные имена не ошибка, чтобы конфиг с настройкой
 * из более новой версии читался и старой, но о них предупреждает лог: опечатка в имени иначе молча
 * вернула бы значение по умолчанию.
 */
@Slf4j
public class ConfigXmlReader {

    public static ConfigRootXml read(File file) {
        // Реализация JDK берётся явно: в classpath Maven может оказаться другая
        var factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.IS_COALESCING, true);
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try (var input = new FileInputStream(file)) {
            var reader = factory.createXMLStreamReader(input);
            try {
                var root = readRoot(reader);
                if (!root.getUnknownNames().isEmpty()) {
                    log.warn("gitver: ignoring unknown settings file={} names={}", file, root.getUnknownNames());
                }
                return root;
            } finally {
                reader.close();
            }
        } catch (Exception e) {
            throw new RuntimeException("Unable to read config file=" + file + ": " + e.getMessage(), e);
        }
    }

    private static ConfigRootXml readRoot(XMLStreamReader reader) throws XMLStreamException {
        while (reader.next() != XMLStreamConstants.START_ELEMENT) {
            // комментарии и инструкции до корневого элемента
        }
        var root = new ConfigRootXml();
        readAttributes(reader, root.getConfig(), root.getUnknownNames());
        while (nextChild(reader)) {
            if ("branch".equals(reader.getLocalName())) {
                root.getBranch().add(readBranch(reader, root.getUnknownNames()));
            } else {
                var name = reader.getLocalName();
                if (!setProperty(root.getConfig(), name, readText(reader))) {
                    root.getUnknownNames().add(name);
                }
            }
        }
        // Проверяет, что после корневого элемента нет мусора
        while (reader.hasNext()) {
            reader.next();
        }
        return root;
    }

    private static BranchXml readBranch(XMLStreamReader reader, List<String> unknownNames) throws XMLStreamException {
        var location = reader.getLocation();
        var config = new Config();
        var pattern = reader.getAttributeValue(null, "pattern");
        readAttributes(reader, config, unknownNames);
        while (nextChild(reader)) {
            var name = reader.getLocalName();
            var value = readText(reader);
            if ("pattern".equals(name)) {
                pattern = value;
            } else if (!setProperty(config, name, value)) {
                unknownNames.add(name);
            }
        }
        if (pattern == null) {
            throw new IllegalArgumentException("<branch> has no pattern line=" + location.getLineNumber());
        }
        return new BranchXml(pattern, config);
    }

    /**
     * Атрибуты с префиксом, например {@code xsi:schemaLocation}, к настройкам не относятся и пропускаются,
     * {@code pattern} читает {@link #readBranch}.
     */
    private static void readAttributes(XMLStreamReader reader, Config config, List<String> unknownNames) {
        for (int i = 0; i < reader.getAttributeCount(); i++) {
            var prefix = reader.getAttributePrefix(i);
            var name = reader.getAttributeLocalName(i);
            if ((prefix != null && !prefix.isEmpty()) || "pattern".equals(name)) {
                continue;
            }
            if (!setProperty(config, name, reader.getAttributeValue(i))) {
                unknownNames.add(name);
            }
        }
    }

    /**
     * Переходит к следующему дочернему элементу.
     *
     * @return {@code false}, если родительский элемент закончился
     */
    private static boolean nextChild(XMLStreamReader reader) throws XMLStreamException {
        while (true) {
            var event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                return true;
            }
            if (event == XMLStreamConstants.END_ELEMENT) {
                return false;
            }
        }
    }

    /**
     * Собственный текст элемента. Вложенные элементы пропускаются.
     */
    private static String readText(XMLStreamReader reader) throws XMLStreamException {
        var text = new StringBuilder();
        var depth = 1;
        while (depth > 0) {
            switch (reader.next()) {
                case XMLStreamConstants.START_ELEMENT -> depth++;
                case XMLStreamConstants.END_ELEMENT -> depth--;
                case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA, XMLStreamConstants.SPACE -> {
                    if (depth == 1) {
                        text.append(reader.getText());
                    }
                }
                default -> {
                }
            }
        }
        return text.toString();
    }

    /**
     * @return {@code false}, если настройки с таким именем нет
     */
    private static boolean setProperty(Config config, String name, String value) {
        switch (name) {
            case "strategy" -> config.setStrategy(parseStrategy(value.trim()));
            case "versionFormat" -> config.setVersionFormat(value);
            case "tagFormat" -> config.setTagFormat(value);
            case "tagMessage" -> config.setTagMessage(value);
            case "snapshotSuffix" -> config.setSnapshotSuffix(value);
            case "buildMetaFormat" -> config.setBuildMetaFormat(value);
            case "forbidRelease" -> config.setForbidRelease(parseFlag(name, value.trim()));
            case "uniVersion" -> config.setUniVersion(parseFlag(name, value.trim()));
            case "uniVersionRoot" -> config.setUniVersionRoot(value.trim());
            case "excludePaths" -> config.setExcludePaths(parseList(value));
            case "releaseLifecycleGoal" -> config.setReleaseLifecycleGoal(parseTask("<" + name + ">", value.trim()));
            default -> {
                return false;
            }
        }
        return true;
    }

    /**
     * Одна фаза или цель Maven. Значение с пробелом - ошибка: Maven принял бы {@code install deploy}
     * за одну несуществующую задачу.
     *
     * @param source откуда значение, для сообщения об ошибке
     * @return {@code null} для пустого значения
     */
    public static String parseTask(String source, String value) {
        if (value.isEmpty()) {
            return null;
        }
        if (value.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException(source + " must be a single phase or goal value=" + value);
        }
        return value;
    }

    private static IncrementStrategy parseStrategy(String value) {
        if (value.isEmpty()) {
            return null;
        }
        return Stream.of(IncrementStrategy.values())
                .filter(strategy -> strategy.name().equals(value))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown <strategy> value=" + value
                        + " allowed=" + Arrays.toString(IncrementStrategy.values())));
    }

    /**
     * Пустой элемент включает настройку: {@code <uniVersion/>}. Опечатка - ошибка, а не {@code false}:
     * иначе она молча сняла бы запрет релиза.
     */
    private static boolean parseFlag(String name, String value) {
        if (value.isEmpty() || "true".equalsIgnoreCase(value)) {
            return true;
        }
        if ("false".equalsIgnoreCase(value)) {
            return false;
        }
        throw new IllegalArgumentException("Unknown <" + name + "> value=" + value + " allowed=[true, false]");
    }

    private static List<String> parseList(String value) {
        return Stream.of(value.split(","))
                .map(String::trim)
                .filter(item -> !item.isEmpty())
                .collect(Collectors.toCollection(ArrayList::new));
    }
}
