---
title: "[2.4.0][DOCS] Javadoc completion — clear ~100 missing-doc warnings, restore the strict release gate"
labels: [2.4.0-train, docs, quality]
status: IN PROGRESS (2026-12-25) — the drift watch wired into the CI (the ratchet at 100, the growth blocks the push); IndexVerifyReport cleared as the pattern demo; the remaining ~100 mechanical warnings tracked in 07-javadoc-warnings-2026-12-25.txt
---

## The debt

The release profile gates the javadoc jar on `doclint missing+syntax,
failOnWarnings=true`. The December waves (76/79/82/84/86 + the search-query
era) grew ~100 missing-doc warnings (the analyzer's Damerau/tier methods,
the blob family's early stubs, the find overloads' params, IndexVerifyReport's
record components, the search-query operators, XdStorageConfig) — the strict
gate blocked the 2.3.0 tag (the run of 2026-12-22).

The blob family, the interfaces' find/findNearest, the analyzer's top
methods and the search manager were documented PROPERLY in the 2.3.0 round;
the remainder = the mechanical completion.

## The acceptance

- [ ] `mvn -Prelease javadoc:jar` = zero warnings;
- [ ] the pom returns to `failOnWarnings=true`;
- [ ] the docs written to the house standard (the semantics, not the
      «the X value» stubs).

## The drift watch (2026-12-25) — РАНЬШЕ ОТМЕЧАТЬ, как приказал владелец

**The CI gate (ci.yml) carries the javadoc drift-watch step on every push:**
the release-profile javadoc runs fresh, the doclint warnings are counted and
reported (::warning), and the count is RATCHETED at 100 (the audited
2026-12-25 level): the growth on a wave blocks the push. The ratchet drops to
0 as the wave clears, then the pom flips back to failOnWarnings=true.

**The precise debt list:** 07-javadoc-warnings-2026-12-25.txt (100 rows:
file | line | warning). The distribution: 29 no @return, 21 no comment,
7 no @throws, 3 no @param for transaction, 2 default-ctor, the rest = the
missing @params (the fts manager, the yaml reader, IndexVerifyReport's ctor —
fixed 2026-12-25 as the pattern demo).

**THE FIX PATTERN (proven on IndexVerifyReport, 13 → 0):**
- the ctor @params: the javadoc block with one line per param;
- the getters/setters: doclint wants the EXPLICIT `@return` tag — the
  summary line alone does NOT count (the trap of the wave);
- the "no comment" members: the semantics, not the «the X value» stubs.

**The wave protocol:** take the list file → fix a file → `mvn clean -o -q
&& mvn -Prelease javadoc:jar -o` → recount → repeat. When the count hits 0:
flip the pom's failOnWarnings=true, drop the CI ratchet to 0, close the task.
THE TRAP: javadoc:jar skips the regeneration when the apidocs look fresh —
`mvn clean` before every honest count.

## The wave status (2026-12-25, session 1)

Cleaned: IndexVerifyReport (13→0), FullTextStatus (10→0), NullCriterion (5→0)
— 28 warnings fixed. THE SURPRISE: the fresh full scan re-lists 100 — the
composition MOVED (the early scans covered fewer sources): ObjectFieldInfo 10,
Resource +4, ResourceCache +4 are the newly surfaced members (including the
session's own additions). THE TRUE DEBT > 100. The ratchet stays at 100 (the
freeze), the precise fresh list = 07-javadoc-warnings-2026-12-25.txt (regenerated
each wave). The counter stays suspiciously round — never trust the count, diff
the LISTS.

## Раунд 2 (2026-12-25, продолжение волны)

Починено: fts-менеджер (20→0 — find ×2, search, insert/update/delete, statusOf,
ctor), FullTextStatus (10→2: enum-константы BUILT/MISSING получили javadoc),
SnapshotVersionRegistry (15→1: append/readVisible/hasEntry/truncateBelow/clear/
ctor), SnapshotVersion (4 поля), StaleSnapshotException (2 ctor), Snowball-стеммеры
(@param/@return). NullCriterion (5→0, + починена битая @link).

**ОТКРЫТИЕ ИНСТРУМЕНТАЛЬНОЕ:** doclint за прогон emits ~100 warnings MAX при
пуле БОЛЬШЕ — состав плавает между прогонами (исправленные исчезают, другие
появляются). Итерации до нуля = несколько проходов волны. Честный пересчёт
только после `rm -rf target/reports/apidocs` (apidocs живут в target/reports,
не в target/apidocs — две очистки не туда съели час). javadoc:jar skip'ается
по timestamp javadoc-jar — rm jar не помогает, только mvn clean или rm
reports/apidocs.

Текущий список: 07-javadoc-warnings-2026-12-25.txt (100 строк, свежий срез —
файлы-победители из списка ушли). Верхушка остатка: StringTermsDelta 13,
StringTermsCatalogue 12, yaml-reader 11, ObjectFieldInfo 10.
## Прохождение 2 (2026-12-25, продолжение)

StringTermsDelta 13→5 (геттеры/сеттеры/методы задокументированы; осиротевший
дублированный javadoc и дублированное поле id вычищены — урок: batch-python
правки проверять компиляцией немедленно). Состав снова поплыл: вскрылся
StringTermsHit (11) — пул продолжает раскрываться проход за проходом.

Текущий верх: Catalogue 12, yaml-reader 11, StringTermsHit 11, ObjectFieldInfo 10.
Оценка пула: ~150-170 суммарно; каждый проход съедает ~25-40 и вскрывает новый слой.
## Копенгагенский гвоздь (2026-12-25): «ровно 100» = КАП ИНСТРУМЕНТА

`-Xmaxwarns` javadoc по умолчанию = 100. Пул больше: каждый проход с чистого
листа выдаёт ровно 100, но состав плавает (исправленные исчезают — мой фикc
IndexVerifyReport/FullTextStatus/NullCriterion/Registry/manager подтверждён
отсутствием в свежих списках). Для честного подсчёта пула: <additionalJOptions>
в pom с -Xmaxwarns 2000 (два отдельных аргумента — через -Dproperty
комма-склейка даёт «invalid flag»).

Исправлено в этом заходе (батчи 1–3): гейты резолвера (2), CacheContext,
ClassInfo ×2, ClasspathException ×2, ExceptionSurface (3-арговый wrap),
FolderVerifier, ChangeRegistry, FKResource (3-арговый arm), Analyzer (ctor +
getInstance), FullTextSearchField (аннотация), Provider (sweepBlobs),
ServicesLocator — ~15 предупреждений.

Дальше — тем же протоколом по свежему списку.

## THE LANGUAGE DISCIPLINE (2026-12-25): ALL project artifacts in English. The Russian rounds in THIS file and in 02 (the early sections) are translated progressively; the remaining Cyrillic lines = the translation TODO of the next session (02: ~83 lines, 07: ~34, 03: ~3). The base content data keeps its own language.
