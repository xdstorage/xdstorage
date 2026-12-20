---
title: "[2.3.0][READWRITES] The read-only mount writes to the base at the first open — the replay fold persists without a writer"
labels: [2.3.0-train, engine, durability, design, real-user]
status: done (variant A, 2026-12-21) — the owner approved A; the read-only mount's recovery = memory-only (the locator: the marker creation, the discard sweep, the v1 compaction, the v2 fold skipped; the resource: the checkpoint + the settlement skipped); the pin 1/0
---

## The source

The external user's second report (2026-12-21), the finding 4: «Мост без
--write при первом открытии после закрытия писателя переписывает
tx-commit.yaml и journal/tx-journal-v2.log. Повторное открытие файлы не
трогает. Мне не страшно, но два читателя, открывшиеся одновременно первым
открытием, могут писать в один журнал».

## The mechanism (the reading)

The first open after the writer's close finds the un-checkpointed journal →
the recovery REPLAYS it → the fold/checkpoint PERSISTS (the replay writes the
folded state + the tx bookkeeping). The subsequent opens see the clean state
and touch nothing. The read-only MCP mount therefore WRITES to the base
folder on the first open — the contract violation in spirit (the mount = the
reader) and the race surface: the two read-only mounts opening simultaneously
into the not-yet-folded journal both persist.

The lock contract: the exclusive writer lock = one process; the read-only
mounts = the MULTIREAD lock-free shape — exactly why two readers CAN race:
nothing arbitrates them.

## The design question (the owner's call)

- **A. The read-only replay = the memory only**: the read-only mount replays
  the journal into its in-memory view and NEVER persists (no fold, no tx
  bookkeeping writes). The first WRITER to open performs the fold as today.
  The cost: every read-only open replays (the cold path for the stale
  journals only — the common case = the writer folded at its graceful stop).
- **B. The documented behavior**: the first-open replay fold = the recovery,
  not a write; document it + the honest race note (the multi-mount first-open
  = serialize externally). The cheaper path; the surprise stays.
- **C. The rename-based arbitration**: the first reader claims the fold by an
  atomic rename (the journal → the folding marker); the others wait/skip.
  The middle complexity.

## The acceptance

- [x] the pin `XdStorageReadOnlyReplayPinTest` 1/0: the writer commits three
      txs (the coordinator journals pending); the read-only mount opens,
      serves the recovered records, closes — tx-commit.yaml and
      tx-journal-v2.log stay BYTE-IDENTICAL; the second mount = also clean
      (the user's observation preserved); the writer's open keeps every
      record (the fold = its work again);
- [x] variant A everywhere the first open wrote: the locator's marker
      creation, the v2 discard sweep, the v1 compaction, the v2 fold; the
      resource's checkpoint-if-too-big + the journal settlement. The race
      surface = gone (the mounts write nothing, nothing to race).
