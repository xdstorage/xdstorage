---
title: "[2.3.0][RELEASEDOCS] Релизные дополнения документации для внешнего заказчика — bare-JRE CI job, CHANGELOG 47–63, examples-аудит, упрощения 56/57; готово сейчас: DEPLOYMENT.md + build-time врапперы + KB-глаголы в MCP-доках"
labels: [2.3.0-train, P0, docs, release-prep]
status: done (2026-12-20: DEPLOYMENT.md; bare-JRE гарантия в билде — врапперы шипятся в jar, exec:exec-генерация на prepare-package; bare-jre.yml CI job — Adoptium JRE без javac + write/read/FTS смоук; MCP_DOCUMENTATION перенесён в docs/ + «Worked examples — the real wire captures»; MODEL-GUIDE § 18 walkthrough; DEPLOYMENT § 3.3 shell-транскрипт; CHANGELOG для KB-программы добавлен в Unreleased; examples-аудит: скрипты переключены на KB (py-синтаксис + живой /search ✓), load_zcode_memory помечен legacy; examples/task-manager добавлен в DEPLOYMENT § 2 как полный пример. Остаток: глубина examples-покрытия и упрощения → 56/57 (их порядок). Estate: tools 89→90/0/0, движок 2301/0/0.

## Summary

Внешняя компания оценивает использование XdStorage. Запрос владельца:
(1) артефакты работают на голой JRE; (2) полный гайд развертывания;
(3) объяснение текущей модели MCP; (4) как написать свою модель;
(5) полноценные examples. Часть выполнена сразу (см. status), остальное —
релиз-чеклист в этом файле.

## Выполнено сейчас (2026-12-19)

1. **Bare-JRE гарантия в билде**: exec:exec GenerateWrappers на
   prepare-package (tools pom) — врапперы всех классов (KB-модель + entities)
   шипятся ВНУТРЬ jar; смоук собранного jar: deep read + write на голом
   `java -jar` (id=2008 через ретрай). До этого: model/*Wrapper в jar = 0 —
   первый ленивый доступ (memory_read) падал бы на JRE без javax.tools.
   Третья семья отказов шима («trying to double insert» — снапшот-копии)
   добавлена в collision-детектор.
2. **docs/DEPLOYMENT.md**: артефакты/JRE, embedded quick-start, tools jar
   (CLI/sidecar/MCP/shell), экосистема run_all, bootstrap KB-базы,
   операционные рутины, прод-чеклист. README-указатель. EMBEDDING — строчка
   об автогенерации врапперов tools-jar'ом.
3. KB-семейство уже описано: MCP_DOCUMENTATION (memory_write/update/link_add/
   acceptance + FTS index-скоуп), AGENT-ACCESS (The KB cycle + роуты
   /document /link /acceptance), SHELL-GUIDE (KB-команды), MODEL-GUIDE
   (автору модели + § 16 чеклист).

## Релизный чеклист (остаток, по порядку)

1. ~~**Worked examples в MCP_DOCUMENTATION**~~ — ВЫПОЛНЕНО 2026-12-19 (вечерний
   раунд): секция «Worked examples — the real wire captures» с реальными
   парами запрос/ответ (memory_tags/search/read, storage_fulltext_search с
   index-скоупом, tasks/links/query/health, gated-четвёрка); сам файл
   перенесён из analysis/ в docs/ (ссылки поправлены, README в т.ч.).
   + 2026-12-20: nuance-строка — поиск по ТЕЛАМ = класс DocumentParagraphEntry
   (не DocumentEntry); найдено bare-JRE пробой (find по DocumentEntry = 0,
   слово в параграфе — законно).
2. ~~**MODEL-GUIDE § 18 «Своя модель за 30 минут»**~~ — ВЫПОЛНЕНО 2026-12-19:
   сквозной walkthrough (Book/Review: аннотации → билд с врапперами →
   create/seek/FTS → reopen) + указатель на DEPLOYMENT § 3.3 (живой
   shell-транскрипт добавлен в DEPLOYMENT).
3. ~~**Bare-JRE CI job**~~ — ВЫПОЛНЕНО 2026-12-20: `.github/workflows/bare-jre.yml`
   — build (JDK, jar с врапперами) → bare-jre-smoke (Adoptium JRE без javac,
   assert `bin/javac` отсутствует; sidecar write→deep-read→FTS цикл на
   `java -jar`). Локальный доказательный прогон ДО CI: jlink-рантайм без
   компилятора, KB-копия (deep read+lazy paragraphs) и fresh-база
   (write+cascade+FTS) — ALL GREEN на голой JRE. Попутно найден и
   канонизирован wrapper-type leak (435 файлов, см. serialization-пин). (и заметка: generate-wrappers exec:exec использует
   `${java.home}/bin/java` без `.exe` — при появлении Windows-джобы в CI
   заменить на platform-чувствительную запись или antrun): CI-воркфлоу, собирающий jar и запускающий смоук
   (sidecar + /document + /document?slug) на runner'е БЕЗ JDK в PATH
   (сейчас сборка шипит врапперы, но авто-проверки нет — регрессия билдовой
   обвязки немая). Приёмка: red при исчезновении врапперов из jar.
2. **CHANGELOG**: семейство 2.3.0 не описано (47 FTS, 58–63 KB-программа,
   55 FTS-phase-2) — Unreleased-блок по Keep-a-Changelog; после — 56/57
   (упрощение и факты) аккуратно поверх, не конфликтуя.
3. **Examples-аудит**: examples/ (task-manager, task-board) + scripts/
   (agent-memory-demo, qwen_memory_chat) — проверить запускаемость на
   2.3.0 (после KB-ретаргета части скриптов могли отстать), устаревшие
   пометить или обновить; в DEPLOYMENT § 2 добавить ссылку на
   examples/task-manager как полный аннотированный пример приложения.
4. **MODEL-GUIDE § 18 «Своя модель за 30 минут»**: сквозной мини-пример
   (annotations → build → save/search/FTS → reopen), руки-on — сейчас § 1–3
   + § 16 покрывают, но разрозненно.
5. **MCP_DOCUMENTATION**: вынести из analysis/ в docs/ корень (заказчик
   читает docs/, analysis = внутренние) + синхронизировать ссылки.
6. **Упрощения 56/57** (факты → Sources, ONE number per doc, ≤25 слов,
   README ≤150) — поверх всего, последними (конфликтуют с любым параллельным
   док-раундом).

## Приёмка раунда 2026-12-19 (выполненное сейчас)

- [x] `java -jar` sidecar: POST /document → id=2008 (ретрай через
      снапшот-двойники), GET /document — параграфы гидратированы
- [x] jar содержит врапперы модели (93 wrapper-класса: Simple/Unmodifiable/
      IdObservable на DocumentEntry/TaskEntry/ProjectEntry/SkillEntry/
      TaskLinkEntry/entities)
- [x] Тесты: движок 2300/0/0, tools 73/0/0 (см. прогон ×3 в 63/64-раунде)

Estimate: остаток чеклиста — 1–2 sess.

## References

- запрос владельца 2026-12-19 («компания хочет использовать», 5 пунктов);
- docs/DEPLOYMENT.md (новый), docs/EMBEDDING.md § Running on a JRE,
  docs/AGENT-ACCESS-GUIDE.md § The KB cycle, docs/MODEL-GUIDE.md;
- 56/57 (упрощения), 47/58–63 (KB-программа).
