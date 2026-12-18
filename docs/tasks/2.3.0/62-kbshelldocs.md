---
title: "[2.3.0][KBSHELLDOCS] dbshell под KB-модель — команды docs/doc/labels/note/append/link/accept + SHELL-GUIDE + P0-фикс аллокаторной коллизии на живой базе (KB-era jump)"
labels: [2.3.0-train, P0, kb, shell, docs]
status: done (2026-12-19: команды шела работают (смок на копии — чтение + запись), SHELL-GUIDE дополнен, аллокаторная коллизия закрыта tools-шимом с KB-era jump; живая база не задета)

## Summary

План владельца, пункт 4 (финальный): «dbshell — тоже правим и документацию».
Шел = третья поверхность KB-глаголов (тонкие обёртки XdKbOps — тот же код, что
MCP и sidecar) + строки в SHELL-GUIDE.

## Команды

Чтение (всегда): `docs [n]` — свежие документы; `doc <slug|id>` — ГЛУБОКОЕ
чтение (¶-рендер параграфов); `labels [min]` — карта фасетов.
Запись (`--write`): `note <slug> "<descr>" "<body>" [tags]`; `append <slug>
<text...>`; `link <from> <to> [toKind] [kind]`; `accept <slug> <criteria>` /
`accept <slug> <i> done|undone`. help() дополнен KB-блоком.

## P0 инцидент и фикс: аллокатор × разреженные мигрированные id

Живой смоук поймал: Hi-Lo блок аллокатора стартует ВНУТРИ плотного легаси
диапазона мигрированных id (1..~1806, занято 428 подряд-плотных) и выдаёт
ЗАНЯТЫЕ id; движковый ретрай покрывает «is exists»-семью, отказ cache-вставки
(«concurrent modification») НЕ покрыт, для SingleObject (DocumentEntry!)
retry-петли нет вообще (references entry stage'ится первым). Три ловушки по
пути: (1) движок бэкфилнит сгенерированный id в инстанс ДО отказа — к моменту
catch doc.getId() != null (guard слеп); (2) ретрай в той же tx оставляет
staged references-призрак — правильная форма = своя tx на попытку с rollback;
(3) шаг +1 навсегда ходит по занятому диапазону.

**Фикс (tools-шим, XdKbOps.docWrite)**: каждая попытка = своя tx (rollback
чистит стейджинг); guard по userChosen (явный id не ретраится — честное вето);
первая коллизия = ПРЫЖОК в KB-эру: `max(занятый+1, 2000) + attempt` (свободная
зона после легаси, конвенция kb-playbook); маркер «[doc-write retry N
exhausted, last id M]» в отказе — вызывающий видит, КАК умерло. Движковый
раунд (FQCN-ключи, ретрай-семьи, SingleObject-петля, разреженные
пространства) — файловано в план.

## Документация

SHELL-GUIDE: +7 строк таблицы сессии (KB-блок) с контрактами и KB-era
конвенцией.

## Приёмка

- [x] Смок шела на копии: docs/labels/doc (deep-рендер) + note→append→doc
      (append виден) + link + accept add/toggle — все зелёные
- [x] Прямой зонд docWrite: коллизия → прыжок → id=2001 (в KB-эре)
- [x] SHELL-GUIDE: KB-строки
- [x] Живая база не задета (смок на копии; живая = через sidecar уже проверена
      в 60/61)

Estimate: 1 sess.

## References

- план владельца (пункт 4); 59/60/61 (предыдущие KB-раунды);
- XdShell (KB-команды), XdKbOps.docWrite (ретрай-шим), docs/SHELL-GUIDE.md.
