# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.
See `README.md` for the build commands and the project structure.

## Code Style

- Use regular classes instead of records, even for simple data containers.
- Always use curly braces `{}` for `if`, `else`, `for`, `while`, `do`, `try`, and `catch` bodies — even for single-statement bodies. Never write `if (x) return;` or `if (x) foo = bar;` without braces.
- Always put method bodies, `if`/`else` branches, and loop bodies on a new line — never on the same line as the declaration/condition.
- Always put annotations on a separate line — never on the same line as a field, method, or class declaration.
- In log messages put the unique descriptive part first, then parameters as `key=value` pairs at the end: `log.info("Loading channel receiver={} key={}", receiver, key)`.
- Use `RuntimeException` instead of checked `Exception` — не объявляй `throws Exception` и не кидай `new Exception(...)`. Checked exceptions из сторонних библиотек оборачивай в `RuntimeException`.
- У утилитарных классов (только статические методы) не пиши `final` и пустой приватный конструктор: просто `public class Foo {`.
