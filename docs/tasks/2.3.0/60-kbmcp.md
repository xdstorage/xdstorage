---
title: "[2.3.0][KBMCP] Ретаргет memory_* семейства на KB-модель + эргономичные глаголы (memory_write / memory_update / memory_link_add / memory_acceptance) + сайдкар-близнецы"
labels: [2.3.0-train, P0, kb, mcp, agent-surface]
status: done (2026-12-18: пины 14/0 (XdKbMcpPinTest 2/0 + XdMcpTest 12/0), tools estate 73/0/0, живой смоук на ~/xdstore-kb — POST /document, GET /document, POST /link, бэклинки работают, авто-id продолжил мигрированную последовательность)

## Summary

План владельца, пункт 2: «переписываем MCP клиента (расширяем функционал)».
Семейство memory_* работает с KB-моделью (DocumentEntry/TaskEntry/TaskLinkEntry)
под ТЕМИ ЖЕ именами инструментов — привычки агентов сохранены, семантика выросла.

## Ретаргет (то же имя — новая семантика)

- memory_tags/search/recent/by_id_range → DocumentEntry (labels вместо tags —
  tagsOf научен getLabels); дефолтные поля поиска = slug,description,labels
  (поиск по телу = storage_fulltext_search, честная маршрутизация в описании);
- memory_read = THE DEEP READ (XdKbOps.readDocument): запись + параграфы
  гидратируются внутри собственной транзакции (ленивые дети — thread-bound
  контракт); лояльно к недекларированному классу (found:false + hint вместо
  криптики trust-gate);
- memory_tasks → model.TaskEntry (suffix-match trustedClass), memory_links →
  TaskLinkEntry;
- relay-маппинг (proxy-режим) — новые URL: /document, классы в строках.

## Новые глаголы (gated)

- **memory_write** {slug, description?, body?, tags?, author?} → документ в
  общем проекте, body = paragraphs[0]; ГАРАНТ общего проекта: первый write
  создаёт «common» (висячая ссылка отравляла все ленивые доступы — поймано пином);
- **memory_update** {slug, append_body?, add_labels?} — append в конец
  последнего параграфа (контракт QWEN) + labels; вся запись одним каскадным
  update;
- **memory_link_add** {from, to, to_kind?, kind?, note?} → ребро TaskLinkEntry
  (дефолты DOC + RELATES_TO по контракту LinkKind; identity = пара from/to);
- **memory_acceptance** {op:add|toggle, slug, criteria?|index+done} — чек-лист
  задачи как данные;
- сайдкар-близнецы: GET /document (deep read), POST /document (create),
  POST /link, POST /acceptance (gated) — переименованы из криптичных kb-*/
  doc-* по указанию владельца (2026-12-18, вечерний раунд).

## Сопутствующие фиксы

- requireIdentity: class-aware ветка по startsWith("TaskLink") — TaskLinkEntry
  проходит парную идентичность;
- relay-исключения для новых write-глаголов (локальный gated путь);
- **XdMcpTest ретаргетнут на модель целиком** (fill + 5 тестов) — entities.TaskEntry
  в тестах tools больше нет;
- **surefire fork-per-class** (reuseForks=false) в tools pom: движок ключует
  ресурсы по простому имени — легаси-тесты и модель травят статический реестр
  друг друга в общей JVM; изоляция до движкового FQCN-раунда;
- XdMemoryOps.links → "TaskLinkEntry".

## Приёмка

- [x] Пины: XdKbMcpPinTest 2/0 (полный цикл write→deep read→update→backlinks→
      acceptance + gate на новых глаголах), XdMcpTest 12/0 (ретаргнут)
- [x] Tools estate 73/0/0 (fork-per-class)
- [x] Живой смоук на ~/xdstore-kb: POST /document id=85 (авто-id продолжил
      мигрированную последовательность — head-scan контракт), GET /document с
      параграфами, POST /link id=601, бэклинки count=1
- [x] MCP initialize через мост :9901/mcp — xdstorage-mcp 2.3.0

Estimate: 1 sess.

## References

- план владельца (пункт 2 из четырёх); docs/tasks/2.3.0/59 (миграция), 49
  (модель), 58 (FTS-скоуп);
- XdKbOps — ядро глаголов; XdKbMcpPinTest — пины;
- открытый движковый gap: same-simple-name ресурсы (из задачи 59).
