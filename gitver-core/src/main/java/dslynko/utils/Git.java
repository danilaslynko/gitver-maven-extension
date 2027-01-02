package dslynko.utils;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

@Slf4j
public class Git {
    @Getter
    private final File root;

    public Git(File root) {
        for (var current = root; current != null; current = current.getParentFile()) {
            var gitDir = new File(current, ".git");
            if (gitDir.isDirectory()) {
                this.root = current;
                return;
            }
            if (isGitDirLink(gitDir)) {
                log.debug("found linked git directory - worktree or submodule root={}", current);
                this.root = current;
                return;
            }
        }
        throw new RuntimeException("Could not find git repository for " + root);
    }

    /**
     * В git worktree и в submodule <code>.git</code> - это не каталог, а файл со ссылкой
     * <code>gitdir: /path/to/real/git/dir</code>.
     */
    private static boolean isGitDirLink(File gitDir) {
        if (!gitDir.isFile()) {
            return false;
        }
        try {
            return Files.readString(gitDir.toPath()).stripLeading().startsWith("gitdir:");
        } catch (Exception e) {
            log.debug("could not read git directory link file={}", gitDir, e);
            return false;
        }
    }

    public int execute(String... args) {
        try {
            var command = buildCommand(args);
            log.debug("command: {}", String.join(" ", command));

            var process = Runtime.getRuntime().exec(command, null, root);
            return process.waitFor();
        } catch (Exception e) {
            throw new RuntimeException("Failed to execute git command: " + String.join(" ", args), e);
        }
    }

    public void consumeLines(Consumer<String> func, String... args) {
        try {
            var command = buildCommand(args);
            log.debug("command: {}", String.join(" ", command));

            var process = Runtime.getRuntime().exec(command, null, root);

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    try {
                        func.accept(line);
                    } catch (Exception e) {
                        log.error("Error processing line: {}", line, e);
                        throw new RuntimeException("Error processing git command output", e);
                    }
                }
            }

            var errorOutput = new StringBuilder();
            try (BufferedReader errorReader = new BufferedReader(new InputStreamReader(process.getErrorStream()))) {
                String line;
                while ((line = errorReader.readLine()) != null) {
                    errorOutput.append(line).append("\n");
                }
            }

            var stderr = errorOutput.toString().trim();
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                throw new RuntimeException("Git command failed: " + String.join(" ", args) +
                    "\nExit code: " + exitCode + (!errorOutput.isEmpty() ? "\nError details: " + stderr : ""));
            } else if (!stderr.isEmpty()) {
                log.warn(stderr);
            }
        } catch (Exception e) {
            throw new RuntimeException("Failed to execute git command: " + String.join(" ", args), e);
        }
    }

    /**
     * Теги, достижимые из HEAD, от новых к старым, строками <code>коммит тег</code>. Дата тега хранится с точностью
     * до секунды, поэтому при равных датах первым идёт тег со старшей версией: иначе Git сортирует их по имени и
     * последним релизом оказывается предыдущий. У лёгкого тега нет ни своей даты, ни объекта, поэтому берутся
     * дата и хеш коммита, на который он указывает.
     */
    public void consumeMergedTags(Consumer<String> func) {
        consumeLines(func, "for-each-ref", "--sort=-version:refname", "--sort=-creatordate",
                "--format", "%(if)%(*objectname)%(then)%(*objectname)%(else)%(objectname)%(end) %(refname:short)",
                "refs/tags", "--merged");
    }

    /**
     * Shallow clone хранит историю не до конца: теги и коммиты за её границей не видны, поэтому версии считаются
     * от неполной истории.
     */
    public boolean isShallow() {
        return "true".equals(executeAndGetOutput("rev-parse", "--is-shallow-repository").trim());
    }

    public String executeAndGetOutput(String... args) {
        var sb = new StringBuilder();
        consumeLines(line -> {
            if (!sb.isEmpty()) {
                sb.append("\n");
            }
            sb.append(line);
            log.debug(line);
        }, args);
        return sb.toString();
    }

    private String[] buildCommand(String... args) {
        var command = new ArrayList<>(List.of("git", "-C", root.getAbsolutePath(), "-c", "core.quotePath=false"));
        command.addAll(List.of(args));
        return command.toArray(String[]::new);
    }

    public static Git init(File directory) {
        try {
            var command = new String[]{"git", "init", directory.getAbsolutePath()};
            log.debug("command: {}", String.join(" ", command));

            var process = Runtime.getRuntime().exec(command);
            int exitCode = process.waitFor();

            if (exitCode != 0) {
                var errorOutput = new StringBuilder();
                try (BufferedReader errorReader = new BufferedReader(new InputStreamReader(process.getErrorStream()))) {
                    String line;
                    while ((line = errorReader.readLine()) != null) {
                        errorOutput.append(line).append("\n");
                    }
                }
                throw new RuntimeException("Failed to initialize git repository in " + directory +
                    "\nExit code: " + exitCode + "\nError: " + errorOutput.toString().trim());
            }

            return new Git(directory);
        } catch (Exception e) {
            throw new RuntimeException("Failed to initialize git repository in " + directory, e);
        }
    }

    public List<String> changedFiles() {
        var result = new ArrayList<String>();
        consumeLines(line -> {
            if (line.length() > 3) {
                for (var path : line.substring(3).split(" -> ")) {
                    result.add(unquote(path));
                }
            }
        }, "status", "--porcelain", "--untracked-files=no");
        return result;
    }

    public static String fixPath(String path) {
        return path.replace('\\', '/');
    }

    /**
     * Совпадает ли путь с каталогом (или файлом) либо лежит внутри него. Пустой каталог - корень репозитория.
     */
    public static boolean isInside(String path, String directory) {
        var prefix = directory.endsWith("/") ? directory.substring(0, directory.length() - 1) : directory;
        return prefix.isEmpty() || path.equals(prefix) || path.startsWith(prefix + "/");
    }

    /**
     * Git берёт в кавычки пути со спецсимволами. Не-ASCII символы он не экранирует благодаря
     * {@code core.quotePath=false}.
     */
    public static String unquote(String str) {
        if (str.length() < 2 || !str.startsWith("\"") || !str.endsWith("\"")) {
            return str;
        }
        return str.substring(1, str.length() - 1)
                .replace("\\t", "\t")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\");
    }
}
