const vscode = require('vscode');
const cp = require('child_process');
const fs = require('fs');
const path = require('path');

// gitver-extension берёт версии модулей из достижимых git-тегов, а pom.xml при этом не меняется.
// jdt.ls перечитывает проект только при смене хеша pom.xml, поэтому после checkout или rebase на коммит
// с новым тегом часть проектов остаётся со старой версией, и зависимости между модулями уходят на
// несуществующие jar'ы в ~/.m2: импорты красные, хотя Ctrl+клик по ним работает.
// Расширение следит за <gitdir>/logs/HEAD и, когда меняется набор достижимых тегов gitver
// (по <tagFormat> из .mvn/gitver.xml), принудительно обновляет все Maven-проекты.
//
// Набор модулей jdt.ls тоже не синхронизирует: pom.xml нового модуля попадает в проект родителя,
// и тот лишь обновляется, а модуль, исчезнувший после checkout, остаётся проектом, если от него
// на диске уцелел каталог с target/. Новый модуль открывается файлом вне проекта (без подсветки),
// зависящие от него модули ищут его jar в ~/.m2. Поэтому при любом изменении pom.xml
// расширение сверяет модули реактора с проектами jdt.ls: недостающие импортирует, у исчезнувших
// удаляет с диска target/ и node_modules/, чтобы jdt.ls выкинул проект сам.

const KEY = 'gitver.tags';
const COMMAND = 'gitver.reloadProjects';

// Каталоги модулей реактора: корень и всё, что достижимо по <module> (с профилями) — ровно то,
// что jdt.ls импортирует при старте. pom.xml вне реактора (maven-extension) проектами не становятся
function reactorModules(root) {
  const dirs = [];
  const visit = (dir) => {
    if (dirs.includes(dir)) return;
    let xml;
    try { xml = fs.readFileSync(path.join(dir, 'pom.xml'), 'utf8'); } catch { return; }
    dirs.push(dir);
    for (const m of xml.replace(/<!--[\s\S]*?-->/g, '').matchAll(/<module>\s*([^<]*?)\s*<\/module>/g)) {
      visit(path.resolve(dir, m[1].replace(/[\\/]?pom\.xml$/, '')));
    }
  };
  visit(root);
  return dirs;
}

// Пустые каталоги снизу вверх, включая сам dir
function removeEmptyDirs(dir) {
  let entries;
  try { entries = fs.readdirSync(dir, { withFileTypes: true }); } catch { return; }
  for (const e of entries) if (e.isDirectory() && !e.isSymbolicLink()) removeEmptyDirs(path.join(dir, e.name));
  try { fs.rmdirSync(dir); } catch { /* не пуст */ }
}

// Каталог без завершающего слэша: jdt.ls отдаёт URI проектов с ним
function dirOf(uri) {
  return vscode.Uri.parse(uri).fsPath.replace(/[\\/]+$/, '');
}

// Маски тегов из всех <tagFormat> (корень и ветки): плейсхолдеры ${...} -> *
function tagGlobs(root) {
  let xml = '';
  try { xml = fs.readFileSync(path.join(root, '.mvn', 'gitver.xml'), 'utf8'); } catch { /* нет файла */ }
  const globs = [...xml.matchAll(/<tagFormat>\s*([^<]*?)\s*<\/tagFormat>/g)]
    .map((m) => m[1].replace(/\$\{[^}]*\}/g, '*').replace(/\*+/g, '*'));
  return globs.length ? [...new Set(globs)] : ['*']; // по умолчанию tagFormat = ${version}
}

function git(cwd, args) {
  return new Promise((resolve) =>
    cp.execFile('git', args, { cwd }, (err, out) => resolve(err ? null : out.trim())));
}

async function activate(context) {
  const root = vscode.workspace.workspaceFolders?.[0]?.uri.fsPath;
  if (!root || !fs.existsSync(path.join(root, '.mvn', 'gitver.xml'))) return;
  const gitDir = await git(root, ['rev-parse', '--absolute-git-dir']);
  if (!gitDir) return;

  const log = vscode.window.createOutputChannel('gitver');
  context.subscriptions.push(log);

  let running = false;
  async function reloadAll(reason) {
    if (running) return;
    running = true;
    try {
      const poms = reactorModules(root).map((dir) => vscode.Uri.file(path.join(dir, 'pom.xml')));
      log.appendLine(`${new Date().toLocaleTimeString()} ${reason}: обновляю ${poms.length} проект(ов)`);
      // Как «Java: Reload Projects»: принудительное обновление, без сверки хешей
      await vscode.commands.executeCommand('java.projectConfiguration.update', poms);
    } catch (e) {
      log.appendLine(`ошибка: ${(e && e.message) || e}`);
    } finally {
      running = false;
    }
  }

  async function syncModules(reason, attempt = 0) {
    try {
      const modules = reactorModules(root);
      // includeNonJava: иначе агрегаторы с packaging pom выглядят неимпортированными
      const projects = (await vscode.commands.executeCommand('java.execute.workspaceCommand', 'java.project.getAll',
        JSON.stringify({ includeNonJava: true })) || [])
        .map(dirOf)
        // служебный jdt.ls-java-project живёт в хранилище VS Code, не в папке
        .filter((dir) => dir === root || dir.startsWith(root + path.sep));
      const known = new Set(projects), inReactor = new Set(modules);
      // Модуль, исчезнувший при checkout/pull, остаётся на диске каталогом из игнорируемых target/ и
      // node_modules/, и jdt.ls держит его проектом. Переехавший модуль с тем же artifactId тогда не
      // импортируется. Удаляем только эти два каталога: application-dev.yml терять нельзя, такой модуль
      // останется проектом
      let cleaned = false;
      for (const dir of projects) {
        if (inReactor.has(dir) || dir === root || !fs.existsSync(dir) || fs.existsSync(path.join(dir, 'pom.xml'))) continue;
        for (const d of ['target', 'node_modules']) fs.rmSync(path.join(dir, d), { recursive: true, force: true });
        removeEmptyDirs(dir);
        cleaned = true;
        if (fs.existsSync(dir) && !attempt) {
          log.appendLine(`${new Date().toLocaleTimeString()} ${path.relative(root, dir)}: pom.xml нет, но остались файлы`
            + ' кроме target/ и node_modules/ — проект останется в jdt.ls');
        }
      }
      if (cleaned && attempt === 0) {
        log.appendLine(`${new Date().toLocaleTimeString()} ${reason}: удалены остатки исчезнувших модулей`);
      }
      // Проект без каталога jdt.ls удаляет при refresh, а тот запускает событие удаления файла в проекте.
      // Но pom.xml удалил ещё git, когда в каталоге был target/, и больше событий не будет. Обновление
      // проекта начинается с refresh. Корень workspace на время ожидания оно не держит, deadlock нет.
      // Импорт до удаления упадёт на совпадении имени, если модуль переехал
      const vanished = projects.filter((dir) => !fs.existsSync(dir));
      if (vanished.length && attempt === 0) {
        await vscode.commands.executeCommand('java.projectConfiguration.update', vanished.map((dir) => vscode.Uri.file(dir)));
      }
      if (vanished.length && attempt < 15) {
        clearTimeout(modulesTimer);
        modulesTimer = setTimeout(() => syncModules(reason, attempt + 1), 2000);
        return;
      }
      const added = modules.filter((dir) => !known.has(dir));
      const removed = projects.filter((dir) => !inReactor.has(dir));
      if (!added.length && !removed.length) return;
      const names = (l) => l.map((p) => path.relative(root, p) || '.').join(' ');
      log.appendLine(`${new Date().toLocaleTimeString()} ${reason}: модули`
        + `${added.length ? ' +' + names(added) : ''}${removed.length ? ' -' + names(removed) + ' (не удаляю)' : ''}`);
      // java.project.import сканирует корень и импортирует ненайденные pom. changeImportedProjects не годится:
      // держит корень workspace и ждёт update-заданий jdt.ls, которым корень тоже нужен, — deadlock
      if (added.length) {
        await vscode.commands.executeCommand('java.execute.workspaceCommand', 'java.project.import');
      }
    } catch (e) {
      log.appendLine(`ошибка: ${(e && e.message) || e}`);
    }
  }

  async function check() {
    // во время rebase HEAD скачет; сработаем на финальной записи
    if (['rebase-merge', 'rebase-apply'].some((d) => fs.existsSync(path.join(gitDir, d)))) return;
    const out = await git(root, ['tag', '--merged', 'HEAD', '--list', ...tagGlobs(root)]);
    if (out === null) return;
    const tags = out ? out.split('\n').sort() : [];
    const prev = context.workspaceState.get(KEY);
    if (prev && prev.length === tags.length && prev.every((t, i) => t === tags[i])) return;
    await context.workspaceState.update(KEY, tags);
    if (!prev) return reloadAll(`первый запуск, тегов ${tags.length}`);
    const was = new Set(prev), now = new Set(tags);
    const added = tags.filter((t) => !was.has(t)), removed = prev.filter((t) => !now.has(t));
    const brief = (l) => (l.length > 3 ? `${l.slice(-3).join(' ')} и ещё ${l.length - 3}` : l.join(' '));
    await reloadAll(`теги${added.length ? ' +' + brief(added) : ''}${removed.length ? ' -' + brief(removed) : ''}`);
  }

  context.subscriptions.push(vscode.commands.registerCommand(COMMAND, () => reloadAll('вручную')));

  // fs.watchFile опрашивает stat: работает и для .git внутри папки, и для gitdir worktree снаружи
  const headLog = path.join(gitDir, 'logs', 'HEAD');
  let timer;
  const onLog = (cur, prev) => {
    if (cur.mtimeMs === prev.mtimeMs) return;
    clearTimeout(timer);
    timer = setTimeout(check, 3000);
  };
  fs.watchFile(headLog, { interval: 2000 }, onLog);
  context.subscriptions.push({ dispose: () => { clearTimeout(timer); fs.unwatchFile(headLog, onLog); } });

  // смена тега или модулей, пока VS Code был закрыт: ждём, пока jdt.ls поднимется
  try {
    const api = await vscode.extensions.getExtension('redhat.java')?.activate();
    if (!api) return;
    await api.serverReady();
  } catch (e) {
    log.appendLine(`jdt.ls не поднялся: ${(e && e.message) || e}`);
    return;
  }

  // checkout меняет pom.xml пачкой: сверяемся один раз, когда она закончится.
  // Изменение тоже считается: модуль мог появиться или исчезнуть в <modules>
  let modulesTimer;
  const onPom = () => {
    clearTimeout(modulesTimer);
    modulesTimer = setTimeout(() => syncModules('изменились pom.xml'), 3000);
  };
  const poms = vscode.workspace.createFileSystemWatcher('**/pom.xml');
  poms.onDidCreate(onPom);
  poms.onDidChange(onPom);
  poms.onDidDelete(onPom);
  context.subscriptions.push(poms, { dispose: () => clearTimeout(modulesTimer) });

  await syncModules('запуск');
  await check();
}

module.exports = { activate, deactivate() {} };
