---
title: "[2.3.0][TME10–12] The old enum-index folders after TME9 — measured: 145 of 150 records write-locked, every single-status search wrong; no public rebuild; the inspection blind to all of it — filed by the Task Manager's application round"
labels: [2.3.0-train, engine, search, agent, question]
status: done (2026-12/08, fix/2.3.0-tme10-12): фаза 1 — the misorder is level-walk detectable WITHIN every leaf (the probe, the STOP condition did not fire); фаза 2–3 — the detector at the enum tree's first load + the routing into the 62 rebuild-from-data (the golden heals in place: EQUALS(OPEN) = 5/5, DONE = 142/142, the ids/timestamps intact, durable across the reopen; the pins red-before 5/5 red); E12-a — the records<indexEntries finding in the inspection (pinned); E12-b — OPEN: the search over the removed data dir still ANSWERS the records (the serving mechanism undiagnosed — the new finding, the loud-fail wiring in place, the pin disabled with the reference). THE DESIGN DECIDED (the three owner questions answered):
1. **The upgrade note = MANDATORY** — every folder with an enum-indexed field created before the TME9 fix must migrate (the re-population recipe while the rebuild ships; the loud README/CHANGELOG/release-note with the E10 numbers: 96% write-locked, the single-status searches wrong-worse-than-before).
2. **The detection = YES** — the open-time walk per tree level, the keys checked against the serving comparator's order (the name-string order for the enum trees post-fix). A misordered tree = a finding in inspect + a warning at the open (non-blocking). The measured-not-measured gap (the walk-check never ran) = the probe in this round.
3. **The rebuild = the 62-ROUTING, not a new command** — SEARCHREBUILD-62 already heals a TORN tree in place at the first query (ids/timestamps intact); a MISORDERED tree parses fine so the torn-trigger never fires. The fix: the detection (2) routes the detected misordered enum tree into the SAME 62 rebuild-from-data machinery — the old folder heals in place at the first find. E11's public-surface question rides the DATACLI family (describe/export-data landed; the rebuild exposure = the follow-up if the routing lands without one).
E11's verify-an-index-against-records = the parity comparison lands as the inspect finding (the tm-app's Parity precedent, engine-side). E12: (a) records 0 < indexEntries N = the inspect finding; (b) the null element from a record-less index = FAIL LOUDLY (the silent null = the TME9-class concealment; the designed skip would repeat it).
GitHub issue #193 (the E10–E12 formalization + the questions). The reproduce: the golden folder examples/task-manager/src/test/resources/tme9-golden + CliZombieTest/CliInspectParityTest pins.
---

## Summary

TME9 ([07](07-tme-open-index-gap.md)) is fixed and merged. The fix is forward-consistent, and
07's old-folder caveat names the consequence. The application round measured that consequence
on a real folder — the one the dogfooding filled, copied, 150 tasks built by the pre-fix engine —
and it is larger than "the misnavigation persists":

- **the fixed engine reads an old folder worse than the pre-fix one did.** The single-status
  search for `DONE` answers **0 of 143** (the pre-fix engine answered 142); for `OPEN`, 4 of 6;
- **145 of the 150 records cannot be written** — a real edit of every task: every old `DONE`
  record (143) and the two `OPEN` ones TME9 named (209, 220) are refused; 5 go through;
- **the engine's own inspection and `verify()` say nothing** — the file-level verdict on such a
  folder is OK;
- **nothing public rebuilds a search index**, so the only remedy is to re-populate the folder,
  which re-issues the ids and the timestamps.

The application now serves every such answer from the records with a warning, names the gap in
`inspect`, answers a refused write `INDEX_GAP` with the way out, and its `recipe` describes the
re-population (executed on the copy: 150 of 150 carried, all writable after). That keeps a user
working; it does not make an old folder right. The engine questions are below.

## E10 — the old folders: what the fix leaves, measured

The folder: 150 tasks (143 DONE, 6 OPEN, 1 WIP), 4 projects, 38 tags; the by_status tree was
built by the pre-fix engine; the engine = 2.2.0 with the fix.

| What | The answer | The truth |
|---|---|---|
| `EQUALS(DONE)` through the index | 0 | 143 |
| `EQUALS(OPEN)` through the index | 4 | 6 — 209 and 220 are not returned |
| `IN` over every status | all 150 | 150 |
| the dashboard as the application read it before its guard | 5 tasks: open 4, in progress 1, done 0 | 150: 6, 1, 143 |
| a write, each of the 150 records, one process | 145 refused, 5 go through | — |
| `XdStorageProvider.verify` on the closed folder | OK — 24 files OK, no finding | the tree's order disagrees with its comparator |
| the agent's inspection (`XdAgentStore.inspect`) | OK | the same |

What the fixed engine writes INTO such a folder goes through — and makes the state mixed:

- a new record (a new id block) is writable through add → edit → done → edit → rm;
- a record the fixed engine moves to DONE (601: WIP → DONE) stays writable, and is returned by
  no single-status search: `EQUALS(DONE)` answers 0 of 144. So "the search does not return it"
  and "the write is refused" are the same set only until the fixed engine writes into the old
  tree. The application's finding says the first ("not returned by the search"); `INDEX_GAP`
  says the second, from the refusal itself.

The refusal comes in two sentences, by the site it is thrown from: `object of <tree> with id N
does not exists`, and `search index couldn't be updated because object with id N doesn't exist` —
the second was met by a bulk edit whose first record went through and whose second was refused;
a single edit met the first.

### The questions (the owner's)

1. **The upgrade note.** Is "re-populate or rebuild every enum-indexed folder" mandatory at the
   upgrade? The numbers say so: without it, 96% of this folder's records are write-locked and
   every single-status search is wrong — under the fixed engine, more wrong than before it.
2. **The detection.** A tree navigated by one order and laid out by another should betray itself
   in a walk of each level's keys — whether it does was not measured here. What was: verify and
   the agent's inspection answer OK on it. Should the engine detect the state (a finding, or a
   loud warning at the open)? Until it does, an application has to build the lookup comparison
   itself — as the example does (`examples/task-manager`: `core/Parity`, the golden folder
   `src/test/resources/tme9-golden`).
3. **The rebuild.** 07 leaves the 62-family rebuild-from-data wiring as "a separate decision".
   With it an old folder would heal in place, ids and timestamps intact. The release question
   stands in 07's caveat.

## E11 — nothing public rebuilds or verifies a search index

`IXdFileStorage` offers load (by predicate, by index query), count, registerStructureUpdater,
executeStructureUpdate, watch and backupTo. There is no way to ask "does this index return every
record of the class?" nor "build it again from the records", and `XdStorageProvider.verify`
checks files, not answers (E10). The application re-implements the first in miniature (the 71
parity — `count == find == brute force` — per status and over the union) and can only name the
second as a re-population through its own commands.

**The question:** a public `rebuildSearchIndex(Class, field)` (the 62 family), and a verify of an
index against its records as an engine operation rather than an application's.

## E12 — the lock-free inspection's blind spots

Measured on a folder of one task, with the storage closed (`XdAgentStore.inspect`):

| The damage | The verdict | What it hides |
|---|---|---|
| `data/Task` removed | OK — records 0, indexEntries 1 | the records of a class are gone; the storage opens, loads no Task, and the search index load hands out a **null element**; the application's `list` said "No tasks" |
| `structure/` removed | OK | the id counters and the structure journal are gone |
| `.xdstorage.meta` removed | WARNINGS | — |
| a record truncated (no EOF sentinel) | CORRUPT | — |
| the id index file removed | CORRUPT | — |

The first row is the one that matters: the report holds both numbers and does not compare them.
The application compares them now (`Parity.missingRecords`: records 0 with indexEntries N → a
finding, restore from a copy) and tolerates the null element (counts it: "N of them load no
record").

**The questions:** (a) records 0 < indexEntries N for an entity class — a finding of the
inspection itself; (b) the null element from an index whose records are missing — should a load
skip it, or fail loudly?

## The implementation state (2026-12/08, the round executed)

- **The detector** (XdStorageSearchManager.detectMisorderedEnumTreeOnce): once per session
  per ENUM index, at the FIRST load of the search tree (the engine's open is lazy — the
  classes are the caller's classpath; the first-load walk IS the open-time walk here) —
  the leaf chain vs the serving comparator; a violation = log.warn + the flag;
  non-blocking.
- **The routing** (loadTreeServingRebuild): the flagged tree → rebuildTornTreePair (the
  SAME 62 machinery) + the reload. THE RELOAD TRAP: the reload must run under a FRESH
  internal read tx — the tree's reference wrapper is memoized per (transaction, class,
  id), and a same-tx reload hands back the STALE memoized tree (the first find answered
  the pre-rebuild counts until the fix). The write path does NOT route (the decided
  design): the writes refuse with the app's INDEX_GAP until a status search heals the
  folder.
- **The pins**: TmeGoldenRebuildPinTest (5, red-before 5/5 red — the filed 3-of-5
  numbers); the golden heal = EQUALS(OPEN) 5/5, DONE 142/142, the 71 parity, the
  durability, the ids/timestamps intact, the writes unlocked. The example's golden pins
  flipped (CliZombieTest/CliProcessTest — the healed semantics; the retry-vs-rebuild
  race documented in the invariant pins).
- **E12-a FIXED**: the inspection compares the counters (records < indexEntries = the
  RECORDS GONE finding, the verdict upgraded past OK) —
  XdStorageRecordsGoneLoudPinTest, pinned.

## The gates

- the engine suite ×3 = BUILD SUCCESS ×3 (2155 tests / 0 failures / 0 errors / 11 skipped
  = the previous 10 + the E12-b disable);
- the example suite = 245/0f/0e (the golden pins flipped);
- the golden folder untouched (the red-before stand; every experiment on copies).
- **E12-b OPEN — THE NEW FINDING**: the loud-fail wiring is in place
  (failLoudlyIfRecordsGone — the class's data directory gone = the loud refusal), BUT
  the diag measured the search over the FULLY REMOVED data directory still ANSWERS the
  records (EQUALS(b0) = 2 with data/LsAccountClassHash gone) — the serving mechanism
  survives the data-file deletion and is UNDIAGNOSED; the pin is disabled with the
  reference until that round. The concealment (the search answering from a source the
  folder no longer holds) is bigger than the null-element question the owner asked.

## The phase-1 probe fact (2026-12/08, the question E10.2 measured)

`TmeGoldenTreeWalkProbeTest` (the example module) walked the golden search tree's leaf
chain in the layout order and checked the key sequence against BOTH orders:

- **the misorder betrays itself WITHIN EVERY LEAF** — 2 leaves (63 + 84 entries = the 147
  records), an intra-leaf serving-order violation in EACH (the leaf's keys run
  OPEN…OPEN,DONE…DONE — the declaration order — while the serving order is alphabetical,
  DONE before OPEN); the detector needs NO inter-node pointers, the per-leaf key sequence
  is sufficient;
- the leaf BOUNDARY is serving-consistent (leaf 1 ends DONE, leaf 2 starts OPEN — D < O
  holds): the misorder is purely intra-leaf;
- the in-memory leaf keys = `XdStorageSearchIndexKey` (the indexed PRIMARY value + the
  owning id); the walk = the firstLeaf chain, the same order the scans and the ranges
  serve.

→ The detection = a per-leaf sortedness check against the serving comparator during the
open-time walk; the STOP condition (the intra-node layout invisible to a walk) did not
fire.

## Reproduce

- E10: the golden folder of the example (`examples/task-manager/src/test/resources/tme9-golden`,
  written by the pre-fix engine, its README next to it) — `CliZombieTest` and
  `CliInspectParityTest` pin the answers; for a real folder, `task-manager inspect` on a copy.
- E11: the API of `IXdFileStorage`.
- E12: `CliInspectParityTest` (the hand-damage helpers: a class's data directory removed, a tree
  deleted, a record truncated) against `XdAgentStore.inspect`.

## References

- [07](07-tme-open-index-gap.md) — TME9, the root, THE OLD-FOLDER CAVEAT (the RC fork);
- [05](05-task-manager-example.md) — the example and its E1–E9 ledger (E10–E12 belong there too,
  once this branch meets main);
- 62 — the search-index rebuild (the 62 family), the candidate path of remedy (b);
- 71 — the search-coverage parity (`count == find == brute force`) the application runs on a
  real folder.
