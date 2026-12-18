---
title: "[2.3.0][ENGINEROUNDS] Движковые раунды из KB-программы — WIP/SKILL, List→Set конверсия (оживление старых YAML), retry-семья + concurrent modification; откаты: pre-validation и same-simple-name refusal (estate-урок)"
labels: [2.3.0-train, P0, engine, kb]
status: done (2026-12-19: движок 2300/0/0, tools 73/0/0; живой смоук — memory_write БЕЗ явного id самозалечивается, id=2004 в KB-эре; два кандидата откатаны с честной фиксацией причин)

## Summary

Пачка «файловано на потом» из KB-программы (59–62) — выполнена по запросу
владельца («исправь всё, буду тестить на другой ИИшке»). Часть прижилась,
часть — откатана estate'ом с фиксацией причин: estate = арбитр, не владелец.

## Прижилось

1. **WIP** в entities.TaskStatus (additive, старые записи валидны) и **SKILL** в
   model.TargetKind (навыки несут slug'и — рёбра ссылаются как на любой target).
2. **List→Set конверсия** в XdStorageObjectField.set: неинстанцируемый
   записанный класс коллекции (старые формы писателя вида
   ConcurrentHashMap$KeySetView) падал в LinkedList-фолбэк читателя, сеттер
   отказывался (List ≠ Set) — поле ТИХО оставалось пустым на каждой загрузке
   (v2.1-каталог FTS так терял words на холодном пути). Теперь сеттер
   конвертирует List в LinkedHashSet (WARN логирует форму) — СТАРЫЕ чужие
   YAML оживают без ребилда. Пин: XdStorageObjectFieldListToSetConversionTest.
3. **Retry-семья расширена** в ClassObjects save-петле: «concurrent
   modification» (отказ cache-вставки) добавлен к «is exists» — та же
   коллизия, увиденная через object-cache. Пин: sparse-id (оба теста
   XdStorageSparseIdPreValidationTest 2/0 — SingleObject + ClassObjects).

## Откатано (estate-урок)

1. **Pre-validation id до стейджинга** (генерация+валидация до веток):
   ломала deferred-FK каскады (child-first лестницы: «unresolved ids at
   commit», autoSaveCascadeJoin) — генерация id ДО ветвей меняла контракты
   deferred-регистрации. ВМЕСТО неё живёт tools-shim в docWrite (своя tx на
   попытку + KB-era jump; доказано живьём id=2001/2004) + расширенный ретрай.
   Движковая петля для SingleObject = отдельный аккуратный раунд (семантика
   стейджинга references-entry).
2. **Same-simple-name refusal** (JVM-wide в реестре — сломал 116 тестов:
   фикс-классы разных баз легитимно делят простые имена; per-base в
   refresh — сломал Tme9-эмуляцию легаси-миграции, которая НАМЕРЕННО сажает
   два Item в одну базу). ВЕРДИКТ: громкая защита УЖЕ существует — resource
   TRUST BOUNDARY (несовпадение записанного FQCN vs запрошенного класса =
   громкий отказ до порчи; доказано живьём в tools-тестах и пином).
   Пин XdStorageSameSimpleNameRefusalTest фиксирует громкость (любой из двух
   guard'ов) + per-base независимость. FQCN-ключи ресурсов = большой
   отдельный раунд, только если понадобится настоящая ко-жизнь.

## Урок estate (в копилку)

Два кандидата в движок откатаны не по слабости идеи, а по estate-верdict'у:
фикс-классы тестов и миграционные эмуляции = легитимные пользователи
«запрещённой» семантики. Порядок: идея → estate → либо приживление, либо
честный откат с записью. Ни один откат не потерян: shim и trust boundary
покрывают практические сценарии.

## Приёмка

- [x] Engine estate 2300/0/0 (2296 + 4 новых пина), tools 73/0/0
- [x] Живой смоук: memory_write БЕЗ явного id на ~/xdstore-kb → id=2004
      (коллизия блока → KB-era jump → свободная зона)
- [x] Пины: sparse-id 2/0, same-simple-name 1/0, list→set 1/0
- [x] Откаты задокументированы с причинами (этот файл)

## References

- 59–62 (KB-программа), 61 (KB-era конвенция id ≥ 2000);
- пины: XdStorageSparseIdPreValidationTest, XdStorageSameSimpleNameRefusalTest,
  XdStorageObjectFieldListToSetConversionTest;
- XdKbOps.docWrite (tools-shim) — рабочее лечение до движкового раунда.
