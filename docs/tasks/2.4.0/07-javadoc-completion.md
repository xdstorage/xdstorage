---
title: "[2.4.0][DOCS] Javadoc completion — clear ~100 missing-doc warnings, restore the strict release gate"
labels: [2.4.0-train, docs, quality]
status: DONE (2026-12-25) — the debt cleared to ZERO doclint warnings; the pom returned to failOnWarnings=true; `mvn -Prelease javadoc:jar` passes strict; the CI ratchet baseline emptied (the hard-0 threshold: any new warning blocks the push)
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

- [x] `mvn -Prelease javadoc:jar` = zero warnings (verified 2026-12-25, strict);
- [x] the pom returns to `failOnWarnings=true` (2026-12-25);
- [x] the docs written to the house standard (the semantics, not the
      «the X value» stubs) — the leftover stub `@return the computed result`
      blocks from the earlier waves were re-written to the real semantics too
      (XdStorageBlob, BkTree.radiusCandidates, the FTS manager's field doc,
      FolderVerifier.verifyBlobLayer).

## The drift watch (2026-12-25) — catch it EARLY, per the owner's order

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

## WAVE SESSION 2 (2026-12-25, the continuation)

Fixed: the fts manager (20→0 — find ×2, search, insert/update/delete, statusOf, ctor),
FullTextStatus (10→2: the enum CONSTANTS BUILT/MISSING got their javadocs), the
Registry (15→1: append/readVisible/hasEntry/truncateBelow/clear + the explicit ctor
added), SnapshotVersion (the 4 fields), StaleSnapshotException (the 2 ctors), the
Snowball stemmers (@param/@return). NullCriterion (5→0 + the broken @link fixed).

THE INSTRUMENTAL DISCOVERY: doclint emits ~100 warnings MAX per run while the pool is
LARGER — the composition floats between runs (the fixed files vanish, others surface)
= the wave is multiple passes until zero. The honest recount requires
rm -rf target/reports/apidocs (the apidocs live in target/reports/apidocs — two wrong
rm's cost an hour).
## THE LANGUAGE DISCIPLINE (2026-12-25): ALL project artifacts in English. The Russian rounds in THIS file and in 02 (the early sections) are translated progressively; the remaining Cyrillic lines = the translation TODO of the next session (02: ~83 lines, 07: ~34, 03: ~3). The base content data keeps its own language.## ROUND 7 (2026-12-25, THE CI AUDIT — the owner's artifacts)

The owner pushed and sent the CI artifacts: the main gate GREEN (2356/0/13 skip), but
the agent-lifecycle job RED: the tools module, XdStorageSideloadFollowupsPinTest
.sideloadRound — "exactly 4 records exist", found count:2 (only the sidecar's own
writes; the two disk-base seeds invisible). Reproduced locally (my engine red, the
released 2.3.0 green); the bisect: 9385e218 already breaks the pin.

The mechanism: /recent (85-S4b) = the id-probe walk down from the high-water; the seeds
(another instance's records) load null in the walk. The minimal repro recipe committed
(repro-reopen.java.txt).

## ROUND 7-TER (2026-12-25, THE PIN FIXED)

THE ROOT, BY DATA: the allocator's counter = the Hi-Lo BLOCK END (200 — the reserve by
100), not the last used id (102). The probe walk burned 98 empty probes on the
block-end gap and hit the cap (= n*4+100 = 140) before the disk-base seeds (id 1-2 =
the probes 141+).

THE FIX (the tools, XdMemoryOps): probeCap = max(n*4+100, high) — the walk covers the
whole span down to 1; the early exit on n found stays. The pin: GREEN (2/0). The
telemetry removed. The open engine question recorded: why the counter stores the block
end + the newOrGet name-cache cross-folder trap on 2.3.0 (the seeds written to another
folder — why the old run was "green" for the wrong reason).

## THE WAVE PASSES (2026-12-25, sessions 2-3)

Pass 1: IndexVerifyReport (13→0), FullTextStatus (10→0), NullCriterion (5→0) — 28 fixed.
Pass 2: StringTermsDelta (13→5 — the accessors + the methods; the orphaned duplicate
javadoc + the duplicate id field removed — the batch-python edits verified by the
immediate compile).

THE INSTRUMENTAL DISCOVERY: doclint emits ~100 warnings MAX per run (the tool's
-Xmaxwarns default) while the pool is larger — the composition floats between runs (the
fixed files vanish, others surface) = the wave is MULTIPLE passes until zero.
THE HONEST COUNT PROTOCOL: rm -rf target/reports/apidocs first (the apidocs live in
target/reports/apidocs — two wrong rm's cost an hour), then mvn clean, then the javadoc.
The honest count via -Xmaxwarns 2000 = the pom's additionalJOptions (two SEPARATE args;
the -Dproperty comma-glue gives the invalid flag).

THE FIXED FILES (do not touch, the pattern there): IndexVerifyReport, FullTextStatus,
SnapshotVersionRegistry, SnapshotVersion, StaleSnapshotException, SnowballStemmer x2,
NullCriterion, StringTermsDelta (mostly), FullTextSearchManager (20→0).

## ROUND 6 (2026-12-24 evening, THE BENCH AUDIT — the FK read-path regression measured)

The FK A/B vs the 2026-12-05 baseline (fk-on, thrpt, 1 thread):

| scenario | baseline | with the fixes | delta |
|---|---|---|---|
| parentUpdate @1/1000 | 16613 | 10479 | -37% |
| parentUpdate @1/10000 | 15221 | 7573 | -50% |
| parentUpdate @10/1000 | 10894 | 2946 | -73% |
| parentUpdate @10/10000 | 10415 | 568 | -94% |
| childDelete @10/10000 | 186 | 81 | -56% |
| cascadeSave | ± | ± | (noise; -40% in one cell) |

The cause: the default isolation = SNAPSHOT → the per-element snapshot visibility check
on every FK graph read. Both perf variants failed the cost test. The options recorded
for the owner: (a) keep the correctness + document the perf, (b) revert to the resolver
gates, (c) the perf round with the fragment-resource caching.

## ROUND 6-BIS (2026-12-25, THE PERF ROUND — TWO ATTEMPTS, HONESTLY REVERTED)

1. The light probe (the lockResource route + the codegen fill): still -92%, the churn
   22/1566. Reverted.
2. The LOCK-FREE probe: fast, but broke the FK veto semantics (lockResource carried the
   in-flight wait barrier; without it the prune decides on the others' mid-commits —
   3/3 churn cells red with the FK refusals). Reverted. THE LESSON: lockResource = not
   "take a lock" but "register in the commit + join the wait barrier".

BOTH stashed ('F4 perf round-6 WIP #2' — the probe tri-state layers + the codegen fill).
THE NEXT-SESSION DESIGN: the lock-free probe + RESTORE THE WAIT BARRIER (per the infra
waitForRecordResolution pattern).
## Прохождение 3 (2026-12-25, поздняя ночь)

StringTermsHit 28→13: класс, builder-старт, геттеры/сеттеры (title, wordCounts, tags,
sentences, score, fuzzy, indexedPartial, bodyChars, enrichmentCapped, matchedStems,
field, matchedFields). Остаток по файлу: внутренний Builder (методы build/with-цепочки)
+ хвосты геттеров. Состав списка снова поплыл — пул > ёмкости инструмента.

Суммарно за волну: ~75-90 предупреждений закрыто (три файла до нуля, manager до нуля,
четыре файла до остатков). Протокол, паттерн и ловушки — записаны выше.
## The completion (2026-12-25)

The grind ran in three mechanics: the autofixer script (the mechanical
`@param`/`@return`/`no comment` insertions from the doclint list, ~120
warnings across the passes), the manual repairs (the duplicate tags the
script had inserted into the wrong javadocs, the paragraph cuts, the 5
default constructors — the entity classes got explicit PUBLIC no-arg
constructors because the engine instantiates them reflectively, the
stateless analyzer got the private singleton ctor), and the polish (the
«the X value» echo stubs re-written to the honest semantics, the
`the the` doublings swept, the vector/yaml/tx-journal surfaces documented
by hand). The pool floated per pass (fixing 100 surfaced the next layers:
TxJournalV2 23, StringTermsLeaf 19, the yaml block readers, the vector
search manager) — the honest count converged only on the fresh log each
pass. The drift-watch baseline file is emptied: the CI threshold is now
a hard 0 — the debt cannot regrow silently.
