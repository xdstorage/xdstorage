---
title: "[2.3.0][MIGRATE-KB] Миграция живой базы в KB-модель — two-folder маршрут (legacy entities → model), id-перенос, дедупликация мусора, холодные фиксы FTS"
labels: [2.3.0-train, P0, kb, migration]
status: done (2026-12-18: 428 documents + 181 tasks + 576 links переехали ~/xdstore-memory → ~/xdstore-kb; экосистема перезапущена на новой базе; живой смоук — скоупed FTS отдаёт полные карточки; бэкап ~/kb-backup-20261218 62MB)

## Summary

План владельца (пункт 1 из четырёх): мигрировать живую базу общей памяти
(/home/evgeny/xdstore-memory: 417–430 MemoryEntry + 180–190 entities.TaskEntry +
327 TaskLink) в KB-доменную модель (model.DocumentEntry / model.TaskEntry /
model.TaskLinkEntry + параграфы/приёмки).

**ПОЧЕМУ TWO-FOLDER (не in-place)**: движок ключует папки данных по ПРОСТОМУ
имени класса (data/&lt;simpleName&gt;/) — entities.TaskEntry и model.TaskEntry
интерливнулись бы в одной папке молча. Старая база = нетронутый навсегда архив;
откат = переподчинение run_all.sh обратно.

## Маршрут и контракты

- источник открывается read-only, таргет = свежая папка (единственный writer);
- id переносятся дословно (explicit-id honoring + head-scan аллокатор на
  counter-less классах); кросс-ссылки в телах («заметка id=84») остаются валидными;
- description заметки → поисково-приоритетное поле документа (новое поле,
  FTS document-index); author добавлен в DocumentEntry (provenance-симметрия);
- свободные строки type/status → labels (enum'ы не угадывают — честный маппинг);
- тело заметки/задачи → paragraphs[0] ("body"); приёмки = честно пусто
  (извлечение = отдельная задача);
- ссылки заметок → RELATES_TO рёбра (author=importer — дефолт LinkKind);
- ПОРЯДОК: явные id (ссылки задач) раньше авто-id (рёбра заметок) — иначе
  пространства сталкиваются (поймано живым вето);
- дедупликация: slug/id-дубли источников пропускаются громко (мусор аллокаторных
  проб: probe-after-conflicts ×2, 3 дубля slug задач доски);
- рантайм-предохранители: guard по папкам (недекларированный класс NPE-ит на
  load), не идемпотентен (уникальные slug'и ветуют второй запуск).

## Engine fixes, выловленные холодным путём (в этом же раунде)

1. **XdStorageStringTermsLeaf.words → HashSet вместо ConcurrentHashMap.newKeySet()**:
   сериализатор записывает конкретный класс (KeySetView), читатель молча теряет
   поле — холодный каталог (после reopen) rode пустые words с v2.1; surfaced
   фильтром 58, читающим words на холодном пути. Ребилд = перемиграция.
2. **enrichCard: unwrap + метаданные с развёрнутого класса**: хит холодного
   поиска = generated SimpleWrapper — field.get читает null (состояние в
   делегате), getEntityClass не раздевает SimpleWrapper-нейминг → getFtsFields()
   пуст → карточки (wordCounts/sentences/best-field) на холодных хитах были
   пустыми с v2.1. Тёплый путь (same-JVM cache hit = сырой POJO) маскировал оба.
3. hitMatchesIndex — тот же unwrap (был отказ «всех подряд»).

## Приёмка

- [x] AUDIT: documents=428 taskParagraphs=179 docParagraphs=428 acceptances=0
      tasks=181 links=576 (327 migrated + 249 note edges)
- [x] FTS smoke: 'durability' → 5 хитов; холодная копия: matched=[description,
      title, labels] words=1; SCOPED document-index → 3
- [x] Живой смоук после рестарта: scoped total=3, карточки полные
- [x] Регрессия: tools estate 71/0/0 (3 пина KB-модели); engine estate — фон
- [x] Бэкап источника: ~/kb-backup-20261218 (62MB, cold, после graceful stop)

## Открытое (вне приёмки)

- **Задача на движок**: same-simple-name классы = молчаливая интерливность папок
  (нужен громкий отказ при регистрации второго класса с тем же простым именем);
- **Задача на движок**: читатель молча теряет поле с незнакомым конкретным
  классом коллекции (KeySetView) — нужен WARN хотя бы;
- getEntityClass не раздевает SimpleWrapper-нейминг (обошли unwrap-ом);
- пины на тёплом пути слепы к cold-resolve багам — практический урок: пинам
  нужен reopen-цикл (применено в KB-пинах);

Estimate: 1 sess (фактически — один вечер с четырьмя холодными фиксами).

## References

- план владельца 2026-12-18 (4 пункта: база → MCP → агент-доки → dbshell);
- docs/tasks/2.3.0/49 KB-DOMAIN (модель), 58 FTIDXSCOPE (скоуп);
- XdKbMigrateMain (tools test tree) — сам runner;
- AGENT-ACCESS-GUIDE § recovery recipe (цикл stop→verify→start).
