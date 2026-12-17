---
title: "[2.3.0][FASTDURABLE] «Подумать»: как сделать durableWrites=true БЫСТРО — от 95× за коммит к ~1–2 fsync на коммит: одна точка барьера (fsync tx-journal COMMITTED) вместо fsync каждого файла; журнал = истина, базы = производный кэш (WAL-философия уже встроена в tx-journal-v2 — нужен только режим fsync-стратегии)"
labels: [2.3.0-train, engine, durability, design, performance, p1]
status: done (LANDED-DEFAULT-OFF) (2026-12-18, feature/fastdurable-54, 65373db8): the durableJournal flag = landed — the journal-fsync sites = the tx commit journal + the v2 COMMITTED + the search-key journal + the yaml-journal factories (isJournalFsync); the resource BASE-file rewrites = durableWrites-only (the derived cache). THE PINS 4/0 (the semantics matrix, the marker-immediate, the W2/W3 windows, the FULL parity). THE BENCHMARK SURPRISE: the per-record-commit profile = the modes DO NOT differ (OFF 25.8 / JOURNAL 27.6 / FULL 26.9 rec/s — the wall = the ~38 ms/commit serial-file bookkeeping, NOT the fsync) → JOURNAL = FREE on the agent profile. THE STRESS REFEREE REFUTED THE DEFAULT-CANDIDATE: the concurrent writers = the journal force = the serialized disk barrier (the 60 s window red) → THE DEFAULT = OFF, the JOURNAL = opt-in (the single-writer/embedded); the group-commit = the follow-up. Filed 2026-12-17

## Summary

The durability audit (2026-12-17) зафиксировал: power-loss safety = opt-in при
**~95× write cost** — и это главный барьер: дефолт OFF, потому что ON = непрактично.
РАЗБОР ЦЕНЫ показывает, что 95× = НЕ цена fsync, а цена **СТРАТЕГИИ**: коммит
трогает N ресурсов → N × (fsync файла + fsync parent dir) при атомарном rename.

**КЛЮЧЕВОЙ ТЕЗИС (проверяемый): tx-journal-v2 УЖЕ даёт дешёвый корректный путь.**
Протокол (2.3.0/19, done): entries → EOF → **COMMITTED (fsync сразу после
phase-1 flush)** → phase-2 (rename'ы баз). Recovery = REDO-only по журналу.
⇒ для защиты от power-loss достаточно **одного fsync журнала с маркером
COMMITTED**: журнал = истина, базы = производный кэш; потерянные после сбоя
rename'ы = восстановятся REDO-реплеем. Ресурсные fsync-ы при этой стратегии
= избыточны.

## THE DESIGN QUESTION (что «подумать»)

**Режим `durableWrites=JOURNAL` (новый, предлагается дефолтом-кандидатом):**
- per-commit: ровно один `fdatasync(tx-journal)` в точке COMMITTED;
- ресурсные файлы = атомарный rename БЕЗ собственного fsync (как при OFF);
- crash-window: маркер дожил → REDO восстанавливает; маркер не дожил → tx
  discarded (базы консистентны, коммита «не было»);
- **открытые вопросы дизайна** (что именно «подумать»):
  1. ordering: маркер-fsync ДО rename'ов (REDO-мир) vs ПОСЛЕ (сегодняшний
     per-file мир) — какой window приемлем для пользователя;
  2. возrotation денег: per-file fsync = оставить как `durableWrites=FULL`
     (текущий strict) для параноиков;
  3. группа-коммит: несколько параллельных коммитов = ОДИН общий барьер
     (amortization до <1 fsync/commit) — группировка с tx-journal уже
     сериализована локами;
  4. fdatasync vs fsync (dir-fsync нужен только при creat — а журналы
     пре-аллоцированы?);
  5. измерение: та же каноническая форма, три руки OFF/JOURNAL/FULL, цель
     JOURNAL ≤ 2–3× от OFF (против 95× у FULL).

## THE PINS (the red-before discipline)

1. **`FastDurableCrashPin`** — JOURNAL-режим: kill -9 после маркера, до
   rename'ов → reopen = запись восстановлена реплеем (RED на текущем коде:
   режима нет).
2. **`FastDurableDiscardPin`** — kill -9 до маркера → запись отсутствует,
   базы консистентны.
3. **`DensityParityPin`** — JOURNAL не меняет плотность/уникальность Hi-Lo
   (стресс-рефери).
4. **`BenchmarkTriplesPin`** — OFF/JOURNAL/FULL в BENCHMARKS.md одной таблицей
   (числа, не оценки).

## Acceptance

- [ ] The design decision recorded (EMBEDDING + the config javadoc): три режима
      OFF/JOURNAL/FULL, семантика окон честно.
- [ ] The mode implemented + the pins 1–3 green.
- [ ] BENCHMARKS.md: тройка измерений, цель JOURNAL ≤ 2–3× OFF.
- [ ] The durability map (база, id=25) + EMBEDDING: обновлённая таблица режимов;
      дефолт-кандидат = решение владельца.
- [ ] Estate ×3 green.

Estimate: 1–2 sess (the design fork + the flag + the pins + the bench).

## References

- docs/tasks/2.3.0/19-txjournal-protocol.md (done) — маркерная машина уже в коде;
- docs/analysis/TX-JOURNAL-DESIGN.md — crash-window matrix;
- EMBEDDING §Files and durability (~95×; эволюция цены 8×→95×);
- The durability audit (the base id=84) — «power-loss миф» при дефолтах.
