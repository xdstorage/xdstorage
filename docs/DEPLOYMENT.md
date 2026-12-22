# DEPLOYMENT — развертывание, включение, настройка

Гайд для эксплуатации: от одной Java-библиотеки в classpath до живой базы
знаний с MCP-поверхностью для агентов. Для записи модели см. MODEL-GUIDE.md,
для агентских сценариев — AGENT-ACCESS-GUIDE.md.

---

## 1. Артефакты и требования

| Артефакт (Maven Central, `io.github.xdstorage`) | Что это | Кому |
|---|---|---|
| `xdstorage` | embedded-движок (ядро, FTS, FK, транзакции) | приложению-владельцу |
| `xdstorage-tools` | fat-jar: CLI + sidecar + MCP + shell (движок внутри) | оператору/агентам |

- **Runtime = голая JRE 8+** (никакого JDK): врапперы сущностей шипятся ВНУТРЬ
  jar на сборке (FP-3), ленивые загрузки не требуют `javax.tools`.
- Сборка из исходников = JDK 8+ и Maven 3.6+.
- Зависимости: slf4j-api (логирование; backlog/logback по вкусу),
  commons-lang3. Ничего серверного.

**Требование честности версии**: все процессы над одной папкой = одна версия
движка (смешение версий = отказ Index-maintenance при открытии на запись).

---

## 2. Встроенное использование (библиотека)

```xml
<dependency>
  <groupId>io.github.xdstorage</groupId>
  <artifactId>xdstorage</artifactId>
  <version>2.3.0</version>
</dependency>
```

Минимальный цикл (полный туториал — MODEL-GUIDE.md § 1–3):

```java
// 1. открыть (папка = база; создаётся при первом открытии)
IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
        "app", "/var/lib/myapp/base", 128, FilesFormat.YAML);

// 2. писать — транзакция обязательна
IXdStorageTransaction tx = storage.beginTransaction();
storage.save(new Note("hello-world", "первая заметка"), tx);
storage.commitTransaction(tx);

// 3. искать (первый indexed '=' = seek по индексу)
Collection<Note> hits = storage.load(Note.class, "by_slug",
        new XdStorageSearchQuery(
            new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS,
                "hello-world"), null), tx);

// 4. полный текст
Collection<XdStorageStringTermsHit> cards =
        storage.find(Note.class, null, "заметк", 10, false, tx);

// 5. закрыть (shutdown-хук чекпойнтит журналы)
storage.shutdown();
```

Собственная модель = аннотации на POJO (`@XdStorageObjectPolicy`,
`@XdStorageObjectId`, `@XdStorageObjectSearchIndex`,
`@XdStorageFullTextSearchField`, `@XdStorageAutoSave`) — рецепты и чеклист
автора модели: MODEL-GUIDE.md (§ аннотаций, § 9 поиск/FTS, § 16 чеклист,
§ 18 walkthrough «своя модель за 30 минут»). Для сборки под голую JRE —
EMBEDDING.md (Running on a JRE): Maven-плагин `xdstorage-codegen` либо
`GenerateWrappers` (в `xdstorage-tools`).

### 2.1 Продукт на xdstorage под голой JRE — рецепт

Чтобы ваше приложение (артефакт на движке) работало на JRE **без JDK** — врапперы
сущностей должны родиться на СБОРКЕ, а не в рантайме. Три шага:

1. **Плагин на сборке** (в pom приложения):
```xml
<plugin>
    <groupId>io.github.xdstorage</groupId>
    <artifactId>xdstorage-codegen-maven-plugin</artifactId>
    <version>2.3.0</version>   <!-- всегда версия движка -->
    <executions>
        <execution>
            <goals><goal>generate-wrappers</goal></goals>  <!-- process-classes -->
        </execution>
    </executions>
</plugin>
```
Плагин сканирует ваши классы и весь compile-classpath (классы движка — тоже
сущности) и кладёт обёртки ВНУТРЬ вашего jar. Без Gradle/без Maven — CLI:
`java -jar xdstorage-tools-2.3.0.jar generate-wrappers --release 8 --output <classes> <classes> <jar-ы>`.

2. **Рантайм без компилятора**: вендорская JRE (в ней нет `javac`) либо jlink-образ:
```bash
jlink --add-modules java.base,java.logging,java.management,java.naming,java.transaction.xa,java.xml,java.sql,jdk.unsupported \
      --strip-debug --no-header-files --no-man-pages --output target/jre
```
3. **Запуск** — обычный `java -cp ...`; рабочая директория может быть read-only.

**Если что-то пошло не так** — движок скажет сам: при отсутствии обёртки на JRE
открытие/первое использование класса падает с сообщением, которое называет и
причину, и фиксы (сгенерировать на сборке / запустить на JDK). Полная таблица
режимов отказа: EMBEDDING.md § «What you will see when a wrapper is missing».

**Верифицировано** (2026-12-20, дерево 2.3.0, [66](tasks/2.3.0/66-jre-consumer-verification.md)):
`bash examples/quickstart/run-on-jre.sh` — 42 обёртки в jar, jlink 65M без
`jdk.compiler`, `QUICKSTART-OK` из read-only CWD и из read-only root-песочницы,
ни одного `./gencode`. Инструменты движка несут ту же гарантию через CI
(`bare-jre`: настоящий Adoptium JRE, `javac` отсутствует — assert, полный цикл
write→read→FTS).

**Полный аннотированный пример приложения**: [examples/task-manager](../examples/task-manager/)
— Task Manager (CLI + GUI на движке): собственная модель (Project/Tag/Task),
транзакции, GUI-first подача, клон-база. Запуск: `examples/task-manager/task-manager.sh` (детали в папке примера).

---

## 3. Инструментальный jar (CLI, sidecar, MCP, shell)

```bash
# всё из одного fat-jar (движок внутри, работает на голой JRE):
java -jar xdstorage-tools-2.3.0.jar <verb> <folder> [...]
```

Глаголы (подробности `--help`): `sidecar` — HTTP-поверхность; `mcp` — MCP over
stdio; `shell` — интерактивный шел; `import-data` / `verify` / `backup` /
`rebuild-index` — операционные; `data-diff <a> <b> [--md]` — data-уровневый дифф
двух баз по id с гранулярностью по полям (аудит backup-vs-live, верификация
миграций — уникально для движка человекочитаемых записей).

Каждая команда печатает заголовок `tools: X, engine: Y` + `storage: <путь>`
(человеку — в stdout; в `--json`-режиме — в stderr, чтобы stdout оставался
машиночитаемым; `--print-path` возвращает storage-строку в stdout).

### 3.1 Sidecar (HTTP для скриптов и агентов)

```bash
java -jar xdstorage-tools-2.3.0.jar sidecar /var/lib/kb --port 18096 [--write]
```

- без `--write` = только чтение (семейство `/search`, `/read`, `/recent`,
  `/tags`, `/fts`, `/document`…);
- `--write` открывает gated POST: `/write` (generic CRUD), `/document`,
  `/link`, `/acceptance` (KB-глаголы), `/write` batch («records» = одна tx);
- **контроль входа (2.3.0/85)**: очередь ограничена (cap 100, свойство
  `xdstorage.sidecar.queue-cap`); при насыщении — честный `503` +
  `Retry-After: 2` вместо молчаливой очереди. Заголовок `Idempotency-Key`
  на `POST /write` делает ретрай после таймаута безопасным (тот же ключ =
  тот же ответ, двойника нет; окно = жизнь процесса);
- nodelay выставляется самим сайдкаром (флаг `-D` не обязателен; явное
  значение оператора выигрывает);
- полные ограничения — **docs/LIMITATIONS.md** (для человека и агента);
- полный справочник роутов: AGENT-ACCESS-GUIDE.md § The sidecar reference.

### 3.2 MCP (Model Context Protocol)

```bash
java -jar xdstorage-tools-2.3.0.jar mcp /var/lib/kb [--write]
```

stdio-сервер; для браузерных/HTTP-клиентов — мост (см. § 4). Инструменты:
`memory_*` (KB: tags/search/read/write/update/link_add/acceptance/tasks/links),
`storage_*` (describe/inspect/query/fulltext_search/fts_status/health/write),
`memory_tasks`, `memory_links`. Модель MCP-поверхности и контракты каждого
инструмента: MCP_DOCUMENTATION.md; строки обязательств — AGENT-ACCESS-GUIDE.md
§ The MCP reference.

### 3.3 Shell (интерактивная отладка)

```bash
java -jar xdstorage-tools-2.3.0.jar shell /var/lib/kb [--write]
```

Живой транскрипт KB-сеанса (реальный вывод, сокращён):

```
xdshell> docs 3
documents (the newest first, 3):
  2000  kb-playbook — КАК ПОЛЬЗОВАТЬСЯ ЭТОЙ БАЗОЙ ЧЕРЕЗ MCP: маршрут агента, глаголы, конвен…
  1806  fts-qwen-phase5-verified — QWEN's night run VERIFIED: the phases 1-5 green…
xdshell> labels 4
labels (count >= 4): {doc=218, memory=117, agents=14, conventions=16, …}
xdshell> doc kb-playbook
id=2000  slug=kb-playbook  type=NOTE  author=zcode-main
  description: КАК ПОЛЬЗОВАТЬСЯ ЭТОЙ БАЗОЙ ЧЕРЕЗ MCP…
  labels: [playbook, agents, must-read]
  ¶ body:
    KB PLAYBOOK — прочти ЭТОТ документ первым, потом работай…
xdshell> note shell-note "шел-запись" "тело через note" shell,kb
created: id=2008 slug=shell-note paragraphs=1
xdshell> append shell-note СДЕЛАНО: append из шела
appended: shell-note paragraphs=1
xdshell> link shell-note surf-task TASK IMPLEMENTS
linked: id=1001 shell-note → surf-task (IMPLEMENTS)
xdshell> accept surf-task первый критерий
acceptance acceptance-add:
  [ ] 0  первый критерий
xdshell> accept surf-task 0 done
acceptance acceptance-toggle:
  [x] 0  первый критерий
```

KB-команды: `docs`, `doc <slug>`, `labels`, `ft`, `note`, `append`, `link`,
`accept`; where-язык: `f status=OPEN labels~=kb`. Справочник: SHELL-GUIDE.md.

---

## 4. Экосистема «общей памяти» (мост + сайдкар + агенты)

Готовые лайфцикл-скрипты (Linux; для Windows — те же команды вручную):

```bash
scripts/run_all.sh /home/user/xdstore-kb     # поднять всё
scripts/stop_all.sh [sidecar-port]           # корректный останов (чекпоинт)
scripts/mcp-ping.sh                          # проверка всей цепочки
```

`run_all.sh` поднимает: sidecar :18096 (seat-держатель записи), mcp-proxy
:9900 (SSE), CORS-обёртку :9901 (`/mcp` — Streamable HTTP, надёжнее; `/sse`),
вебчат :18097. Стоп-контракт: страж → клиенты → мост → sidecar SIGTERM
(shutdown-хук чекпойнтит журналы).

**Подключение агентов**: MCP Streamable HTTP `http://127.0.0.1:9901/mcp`
(надёжнее) или SSE `http://127.0.0.1:9900/sse`; stdio-клиенты —
`scripts/xdmcp.sh memory <folder> --write`. Первое чтение нового агента:
`memory_read {slug:"kb-playbook"}` — база несёт собственный плейбук.

**Честность единственного писателя**: seat = sidecar с `--write`; остальные
процессы = read-only mount (MULTIREAD). Два писателя на папку = отказ лока
(громкий, это нормально).

---

## 5. Bootstrap новой KB-базы с нуля

```bash
mkdir -p /var/lib/mykb && java -jar xdstorage-tools-2.3.0.jar shell /var/lib/mykb --write
```

Минимальная база KB-модели (классы на classpath tools jar):

```
use DocumentEntry
f slug=seed            # пусто — база свежая
```

Либо через HTTP: первый `POST /document` создаёт проект `common` автоматически
(гарантия общего проекта) и объявляет классы (declare-on-first-save). Дальше —
книжный цикл из AGENT-ACCESS-GUIDE.md § The KB cycle (orient → find → read →
write → extend → link → tasks).

**Миграция существующих плоских баз**: `export-data` (источник) →
`import-data` (приёмник; id сохраняются) — рецепт и подводные камни:
docs/tasks/2.3.0/59-migrate-kb.md.

**Свежесть для read-only клиентов (83 AUDIT2)**: читатель без права записи видит базу
**на момент своего открытия** — новые записи попадают в журналы и переносятся в
базовые файлы только при checkpoint (компакте) пишущего процесса. Читателю для
обновления: переподключиться (remount) или дождаться checkpoint писателя.
`verify` при открытых журналах = ORPHANED JOURNAL (не ошибка — некчекпойнченные
коммиты). Команда `compact <folder>` схлопывает журналы в базовые файлы.

**FTS-каталог и батчи (74 FTSCALE)**: полнотекстовый каталог — ОДИН документ;
он переписывается целиком на каждый коммит с FTS-записью. N записей в ОДНОЙ
транзакции = одна перезапись каталога на коммит; N транзакций = N перезаписей.
Массовый импорт батчуйте (`import-data --batch=N`, batch-запись сайдкара,
одна tx на порцию в своём коде) — на базе в десятки МБ каталога разница
кратная. Если тела длинные, а нужен поиск по началу текста —
`@XdStorageFullTextSearchField(maxChars=N)` индексирует префикс
(MODEL-GUIDE §9.1); `fts-status` покажет усечённые поля, хиты пометятся
`indexedPartial`.

---

## 6. Операционные рутины

| Задача | Команда |
|---|---|
| целостность папки | `verify` (shell/tools) — verdict + findings |
| бэкап (quiesced self-contained) | `backup <dest>` (после stop_all — cold copy); папка = cp -r-safe: записи несут хеши, байты в `blobs/` — копировать папку целиком |
| чистка блобов-сирот | `sweepBlobs(folder)` (после удалений; `verify` сначала покажет список) |
| ребилд индекса (после ручного вмешательства) | `rebuild-index <folder>` |
| массовый импорт | `import-data` (batch, ids preserved) |
| обнулить кэш describe | тронуть MODEL.yaml (mtime-кэш самоинвалидация) |

**Журналы/чекпоинты**: `data/<Class>/journal/*.yaml` + базовые файлы;
ORPHANED JOURNAL в verify = нечекпойнченные коммиты (открытие реплеит) —
после graceful stop исчезают. Verdict CORRUPT после честной остановки =
read findings, не угадывать.

---

## 7. Чеклист прод-развертывания

- [ ] одна версия движка во всех процессах над папкой;
- [ ] seat = ровно один процесс с `--write`; остальные — read-only;
- [ ] `--allow-export` НЕ включать на публичных поверхностях (полный дамп = гигантский ответ);
- [ ] бэкап по расписанию: `stop_all` → `cp -r` (cold) → `run_all`;
- [ ] verify после каждого отката/вмешательства;
- [ ] журналы движка (slf4j) направлены в файл — WARN-ы движка = первые симптомы;
- [ ] для браузерных агентов привязка `--bind 127.0.0.1` (по умолчанию), наружу — только через реверс-прокси с аутентификацией.

---

## 8. Указатели

- Модель MCP-инструментов и их контракты: MCP_DOCUMENTATION.md
- Агентские циклы: AGENT-ACCESS-GUIDE.md
- Автору модели (аннотации, индексы, FTS, чеклист): MODEL-GUIDE.md
- JRE/врапперы/платформы: EMBEDDING.md
- Производительность и честные стены: BENCHMARKS.md, DECISION-GUIDE.md
- Полный интерактивный справочник команд: SHELL-GUIDE.md
