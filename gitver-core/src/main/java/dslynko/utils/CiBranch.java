package dslynko.utils;

import lombok.Getter;

/**
 * Ветка или тег, которые CI-сервер сообщил через переменные окружения.
 */
@Getter
public class CiBranch {

    private final String ci;
    private final String variable;
    private final String name;
    private final boolean tag;

    private CiBranch(String ci, String variable, String name, boolean tag) {
        this.ci = ci;
        this.variable = variable;
        this.name = name;
        this.tag = tag;
    }

    public static CiBranch branch(String ci, String variable, String name) {
        return new CiBranch(ci, variable, name, false);
    }

    public static CiBranch tag(String ci, String variable, String name) {
        return new CiBranch(ci, variable, name, true);
    }

    @Override
    public String toString() {
        return (tag ? "tag" : "branch") + " ci=" + ci + " variable=" + variable + " name=" + name;
    }
}
