# GitVer extension

[English](README.md) · **Русский**

[![Maven Central](https://img.shields.io/maven-central/v/io.github.danilaslynko/gitver-extension-maven3)](https://central.sonatype.com/artifact/io.github.danilaslynko/gitver-extension-maven3)

Источники вдохновения:

* [maven-git-versioning-extension](https://github.com/qoomon/maven-git-versioning-extension)
* [axion-release-plugin](https://github.com/allegro/axion-release-plugin)

Версионирование проектов в `maven` осуществляется не самым удобным способом, а именно версия зашивается в `pom.xml`.
Это приводит к тому, при релизе нужно либо создавать лишние коммиты с обновлением номера версии, либо фиксировать версию
вида `1.0-SNAPSHOT` и писать хитрые скрипты для CI/CD, которые посчитают нужные git теги, временно выставят правильную
версию в `pom.xml`, соберут проект и вернут всё обратно.

`gitver-extension` высчитывает версию проекта перед стартом сборки на основе git тегов. Поддерживаются многомодульные
проекты, а также разные форматы тегов. Используется `semver`, как самый распространенный стандарт.

## Использование

Для ветки 2.x выберите один артефакт в зависимости от версии Maven в проекте.

| Maven | Артефакт | Проверено на |
| --- | --- | --- |
| 3 | `io.github.danilaslynko:gitver-extension-maven3` | 3.9.12 |
| 4 (экспериментально) | `io.github.danilaslynko:gitver-extension-maven4` | 4.0.0-rc-6 с POM 4.1.0 |

Требуется JDK 21. Расширения опубликованы в Maven Central, последняя версия указана на значке выше.
При переходе с 1.x замените `gitver-extension` в `.mvn/extensions.xml` на нужный артефакт
и обновите версию. Формат `.mvn/gitver.xml` и короткие команды не изменились.
Для Maven 4 в примере замените окончание `-maven3` на `-maven4`.


1. Создать папку `.mvn` в корне проекта
2. Создать файл `.mvn/extensions.xml` со следующим содержимым:

```xml

<extensions xmlns="http://maven.apache.org/EXTENSIONS/1.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
            xsi:schemaLocation="http://maven.apache.org/EXTENSIONS/1.0.0 http://maven.apache.org/xsd/core-extensions-1.0.0.xsd">
    <extension>
        <groupId>io.github.danilaslynko</groupId>
        <artifactId>gitver-extension-maven3</artifactId>
        <version>2.1.0</version>
    </extension>
</extensions>
```

3. Создать файл `.mvn/gitver.xml` с конфигурацией расширения:

```xml

<config>
    <branch pattern="master"> <!-- Паттерн ветки, по которому будет определяться версия -->
        <strategy>MINOR</strategy> <!-- Стратегия инкремента версии: MAJOR, MINOR, PATCH -->
        <snapshotSuffix/> <!-- Суффикс для SNAPSHOT версий, пустой тег отключает суффикс, если не указан - SNAPSHOT -->
        <tagFormat>${artifactId}-${version}</tagFormat> <!-- Формат git тегов, список плейсхолдеров ниже -->
        <buildMetaFormat>alpha.${git.commit.timestamp}.${git.commit.hash.short}</buildMetaFormat> <!-- Формат метаданных сборки -->
    </branch>
    <branch pattern="pre-master/.*">
        <strategy>MINOR</strategy>
    </branch>
    <branch pattern="release/.*">
        <strategy>PATCH</strategy>
        <snapshotSuffix/>
    </branch>
    <branch pattern="pre-release/.*">
        <strategy>PATCH</strategy>
    </branch>

    <tagMessage>ci: release ${version}</tagMessage>
</config>
```

### Версии в Maven 4

Для автоматической версии в POM 4.1.0 опустите элемент `<version>` самого проекта.
Так можно поступить и с корнем, и с отдельными модулями. У локального родителя и зависимостей
внутри реактора также можно опустить версию. Maven заполнит её при сборке.
Gitver не создаёт `.gitver-pom.xml` в Maven 4.

Gitver читает POM 4.1.0 по правилам Maven 4: понимает `<subprojects>` и прежний `<modules>`, сам находит
подпроекты, если нет ни того ни другого, и восстанавливает координаты, опущенные в `<parent>`.

Если в POM есть собственная версия, включая `<version>${revision}</version>`, Gitver оставляет
её Maven. Модуль, который наследует версию от локального родителя, тоже получает её от Maven.
Тег для таких модулей создаётся с той версией, с которой они собраны. Это важно при переходе с Maven 3.
Чтобы получить вычисленную версию через переменную, задайте связь в `.mvn/maven-user.properties`.

```properties
revision=${gitver.version}
api.version=${gitver.api.version}
```

Gitver предоставляет вычисленную версию корня в `gitver.version` и версии модулей в
`gitver.<artifactId>.version` для уникальных `artifactId`. Если версия указана в POM без `${...}`,
в свойстве будет она. Уже установленные пользовательские
свойства сохраняются. Maven сам раскрывает выражения, поэтому `-Drevision=8.0.0` имеет приоритет.
Без явной настройки Gitver не задаёт `revision` или `api.version`.

### Зависимости между модулями

Для многомодульных проектов удобно для внутренних зависимостей использовать параметры `gitver.<artifactId>.version`,
они добавляются на старте сборки и содержат вычисленные версии всех модулей. Например, можно перечислить все модули в
`<dependencyManagement>` корневого `pom.xml`:

```xml

<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>com.example</groupId>
            <artifactId>module-1</artifactId>
            <version>${gitver.module-1.version}</version>
        </dependency>
        <dependency>
            <groupId>com.example</groupId>
            <artifactId>module-2</artifactId>
            <version>${gitver.module-2.version}</version>
        </dependency>
    </dependencies>
</dependencyManagement>
```

### Плейсхолдеры:

Для `<tagFormat>`:

- `${artifactId}` - идентификатор проекта
- `${version}` - версия проекта
- `${version.major}` - мажорная версия
- `${version.minor}` - минорная версия
- `${version.dotminor}` - минорная версия с точкой в начале, например .1. Опционален при поиске тега.
- `${version.patch}` - патч версия
- `${version.dotpatch}` - патч версия с точкой в начале, например .0. Опционален при поиске тега.
- `${version.prerelease}` - суффикс версии, например SNAPSHOT
- `${version.minusprerelease}` - суффикс версии с дефисом в начале, например -SNAPSHOT. Опционален при поиске тега.
- `${version.build}` - метаданные сборки, например alpha.c23f45k.
- `${version.plusbuild}` - метаданные сборки с плюсом в начале, например +alpha.c23f45k. Опционален при поиске тега.

Для сообщений `<tagMessage>` стандартные плейсхолдеры из проекта.

Для `<buildMetaFormat>`:

- `${git.commit.timestamp}` - время коммита в миллисекундах с начала эпохи Unix
- `${git.commit.timestamp.iso}` - время коммита в ISO формате с учетом часового пояса
- `${git.commit.timestamp.iso.utc}` - время коммита в ISO формате в UTC
- `${git.commit.timestamp.iso.local}` - время коммита в ISO формате в локальном часовом поясе
- `${git.commit.hash}` - полный хеш коммита
- `${git.commit.hash.short}` - короткий хеш коммита (7 символов)
- `${git.commit.author}` - автор коммита
- `${git.commit.author.email}` - email автора коммита
- `${git.commit.message}` - сообщение коммита
- `${build.timestamp}` - время сборки в секундах с начала эпохи Unix
- `${build.timestamp.iso}` - время сборки в ISO формате с учетом часового пояса
- `${build.timestamp.iso.utc}` - время сборки в ISO формате в UTC
- `${build.timestamp.iso.local}` - время сборки в ISO формате в локальном часовом поясе

### Определение ветки

Правила ветки из `.mvn/gitver.xml` выбираются по ветке, которую GitVer ищет в таком порядке:

1. Текущая ветка из Git.
2. Во время rebase — ветка, которую перебазируют.
3. На `detached HEAD` — свойство `-Dgitver-extension.branch=<branch>` или переменная окружения `GITVER_EXTENSION_BRANCH`.
4. На `detached HEAD` — переменные окружения поддерживаемого CI.

Если ни один источник не дал ветку, сборка падает. В сборке pull/merge request берётся ветка-источник, а не целевая:
сборка получает правила feature-ветки и не может выпустить релиз по правилам `main`.

| CI | Признак | Сборка ветки | Сборка pull/merge request | Сборка тега |
|---|---|---|---|---|
| GitHub Actions | `GITHUB_ACTIONS` | `GITHUB_REF` (`refs/heads/*`) | `GITHUB_HEAD_REF` | `GITHUB_REF` (`refs/tags/*`) |
| GitLab CI | `GITLAB_CI` | `CI_COMMIT_BRANCH` | `CI_MERGE_REQUEST_SOURCE_BRANCH_NAME`, `CI_EXTERNAL_PULL_REQUEST_SOURCE_BRANCH_NAME` | `CI_COMMIT_TAG` |
| Jenkins | `JENKINS_URL` или `JENKINS_HOME` | `BRANCH_NAME`, `GIT_LOCAL_BRANCH`, `GIT_BRANCH` без префикса remote | `CHANGE_BRANCH` | `TAG_NAME` |
| CircleCI | `CIRCLECI` | `CIRCLE_BRANCH` | `CIRCLE_BRANCH` | `CIRCLE_TAG` |
| Bitbucket Pipelines | `BITBUCKET_BUILD_NUMBER` | `BITBUCKET_BRANCH` | `BITBUCKET_BRANCH` | `BITBUCKET_TAG` |
| Azure Pipelines | `TF_BUILD` или `BUILD_BUILDID` | `BUILD_SOURCEBRANCH` (`refs/heads/*`) | `SYSTEM_PULLREQUEST_SOURCEBRANCH` | `BUILD_SOURCEBRANCH` (`refs/tags/*`) |
| Travis CI | `TRAVIS` | `TRAVIS_BRANCH` | `TRAVIS_PULL_REQUEST_BRANCH` | `TRAVIS_TAG` |
| Buildkite | `BUILDKITE` | `BUILDKITE_BRANCH` | `BUILDKITE_BRANCH` | `BUILDKITE_TAG` |

Тег не принадлежит ветке, поэтому в сборке тега GitVer падает и просит указать `-Dgitver-extension.branch`.
Значения, которые не являются веткой, GitVer пропускает: `refs/pull/12/merge` у GitHub и Azure, `PR-12` у Jenkins.
`BUILD_SOURCEBRANCHNAME` не используется: Azure кладёт туда только последний сегмент, из `feature/tools` получается `tools`.

TeamCity по умолчанию не передаёт ветку в окружение сборки. Добавьте в конфигурацию сборки переменную окружения
`env.GITVER_EXTENSION_BRANCH` со значением `%teamcity.build.branch%`.

В лог пишется, откуда взята ветка, например
`gitver: detached HEAD, branch from CI ci=GitHub Actions variable=GITHUB_HEAD_REF branch=feature/x`.
Отключить определение по CI можно свойством `-Dgitver-extension.ciBranchDetection=false`
или переменной `GITVER_EXTENSION_CIBRANCHDETECTION=false`.

### Поддержка git worktree

Расширение работает как в основном рабочем каталоге репозитория, так и в связанных `git worktree` — в них `.git`
является файлом со ссылкой на настоящий git-каталог, а не каталогом. Корнем репозитория считается каталог самого
worktree, поэтому пути модулей, `<excludePaths>` и поиск коммитов считаются относительно него. Теги общие для всех
worktree одного репозитория, ветка определяется отдельно для каждого worktree.

```bash
git worktree add ../project-release release-branch
cd ../project-release
mvn gitver-extension:release -Dgitver-extension.releaseLifecycleGoal=deploy
```

Если worktree создан в состоянии `detached HEAD`, ветка берётся из свойства или окружения CI,
см. [Определение ветки](#определение-ветки).

### Поддержка автоматического релиза

Расширение создает goal с названием `gitver-extension:release`. Допустимы варианты с группой и версией.
Аналогично вызову `gitver-extension:prerelease-checks clean verify gitver-extension:tag`.
Maven выполняет все шаги для одного модуля, прежде чем перейти к следующему. Поэтому теги ставятся, только когда
`gitver-extension:tag` дошёл до каждого модуля реактора. Если какой-то модуль упал, тегов не будет.
Режим релиза не передаётся пользовательским свойством, поэтому тесты и вложенные сборки Maven идут как обычно.

Чтобы выложить артефакты в той же команде, укажите фазу `deploy`. Тогда теги ставятся после деплоя последнего модуля,
в том числе после плагинов, которые выгружают весь реактор в конце, например `central-publishing-maven-plugin`:

```bash
mvn gitver-extension:release -Dgitver-extension.releaseLifecycleGoal=deploy
```

На `detached HEAD` вне поддерживаемого CI или в сборке тега укажите ветку, чьи правила нужно применить:
```bash
mvn gitver-extension:release -Dgitver-extension.branch=master
```

По умолчанию во время релиза выполняется goal `verify`. Это можно изменить с помощью параметра
`-Dgitver-extension.releaseLifecycleGoal`:
```bash
mvn gitver-extension:release -Dgitver-extension.releaseLifecycleGoal=package
```

#### gitver-extension:prerelease-checks

Проверяет что в репозитории нет незакомиченных изменений. Неотслеживаемые файлы не учитываются.

#### gitver-extension:tag

Создает из текущей версии тег с сообщением и пушит его в удаленный репозиторий. Если тег уже существует, то
ничего не происходит. Теги всех модулей ставятся, когда цель дошла до последнего модуля реактора.
См. настройки `<tagMessage>` и `<tagFormat>`.

## Сборка

Соберите проект с Maven 3.9.12 и JDK 21. Для тестов нужен Git с настроенными
`user.name` и `user.email`. Для тестов релиза создаются временные репозитории с локальным `origin`.
В интеграционных тестах Git использует только файловый протокол.

```bash
mvn clean install
```

Команда устанавливает оба расширения и запускает модульные тесты и интеграционные
тесты Maven 3. Чтобы также прогнать интеграционные тесты адаптера Maven 4, укажите
абсолютный путь к распакованному дистрибутиву с каталогом `bin`.

```bash
mvn clean verify -Dmaven4.home=/path/to/apache-maven-4.0.0-rc-6
```

`verify` устанавливает артефакты в локальный репозиторий перед интеграционными тестами.
Проект собирается без предварительно установленного Gitver. Версия самой сборки задана в POM.

## CI

Каждый pull request и push в `main` собирает проект и прогоняет все тесты, включая интеграционные тесты на Maven 4.
Trivy отправляет найденные уязвимости во вкладку Security и роняет сборку на критических, для которых есть исправление.

## Релиз

Gitver выпускает сам себя. Запустите workflow **Release** на ветке `main` во вкладке GitHub Actions.
Workflow тестирует и устанавливает расширение, собранное из того же коммита, подключает его через
`.mvn/extensions.xml` и выкладывает проект в режиме релиза. Минорная версия растёт от последнего тега `v*`,
у всех модулей одна версия. Тег `v<версия>` уходит в `origin` только после того, как Maven Central опубликует артефакты.
Правки только в `vscode`, `.github` и README новую версию не дают.

Workflow нужны секреты репозитория.

| Секрет | Значение |
| --- | --- |
| `MAVEN_CENTRAL_USERNAME` | Имя user token с [central.sonatype.com](https://central.sonatype.com/account) |
| `MAVEN_CENTRAL_PASSWORD` | Пароль user token |
| `GPG_PRIVATE_KEY` | Закрытый ключ в ASCII armor, которым подписываются артефакты |
| `MAVEN_GPG_PASSPHRASE` | Пароль этого ключа |
| `RELEASE_DEPLOY_KEY` | Закрытый SSH-ключ deploy key с правом записи. Ruleset `main` пропускает его для тегов и `.mvn/extensions.xml` |

Изменения попадают в `main` только через pull request с зелёными проверками `build` и `trivy`,
а в `release/*` — только через pull request. Force-push и удаление запрещены в обоих случаях.
Новые ветки называются `pre-master/*`, `pre-release/*` или `release/*`.

## Устройство проекта

- `gitver-core` рассчитывает версии по истории Git и графу модулей, проверяет условия релиза и создаёт теги.
  Maven Enforcer запрещает прямые и транзитивные зависимости ядра от Maven API.
- `gitver-extension-maven3` перехватывает чтение POM через `ModelProcessor`.
- `gitver-extension-maven4` применяет `ModelTransformer.transformFileModel` до валидации.

Каждый адаптер читает POM, передаёт в ядро описания модулей `GitverModule` и применяет рассчитанные версии.
У адаптеров свои обработчики событий, Mojo и интеграционные тесты в `src/test/java` (классы `*IT`).
Для проверки одного адаптера вместе с ядром запустите соответствующую команду.

```bash
mvn -pl gitver-extension-maven3 -am verify
mvn -pl gitver-extension-maven4 -am verify -Dmaven4.home=/path/to/apache-maven-4.0.0-rc-6
```

Внутри проекта используйте композицию. Наследование допустимо только от классов внешних API, например Maven. Это проверяет `InheritanceTest`.

Для Maven 3 добавьте `.gitver-pom.xml` в `.gitignore` проекта. Этот файл генерируется при сборке.

## Лицензия

С версии 2.2.0 GitVer распространяется по [лицензии Apache 2.0](LICENSE).
