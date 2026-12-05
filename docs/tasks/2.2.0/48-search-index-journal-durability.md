---
title: "[2.2.0][SRCHJNL] The search-index journal never flushes to disk in any mode — the durability contract + the recovery story"
labels: [2.2.0-train, P2, engine, durability]
status: done (2026-12-03: variant (a) landed — the journal honors durableWrites (the flush+fsync on the durable path); the matrix + the verification recorded below; the pins green)
---

## Summary

`XdStorageSearchIndexJournal` appends under its lock but performs NO flush/fsync —
grep finds no flush/sync/force call in the file (only the `synchronized` appendLock).
The main journals honor `durableWrites`; the search-index journal ignores it in every
mode (the evaluation's §3.3.2 tail). The durability CONTRACT is undocumented: what a
power loss actually loses (the buffered tail? the whole journal?) and what the
recovery costs (the index rebuild from the data files — the BUG-E restoration /
`recoverInfraFromCommittedFiles` path — exists, but its trigger and price are not
written down anywhere a user can find).

## Why

- The docs sell `durableWrites=true` as power-loss safety; a reader who trusts that
  for the search index gets a silently weaker guarantee than the data files.
- The recovery story may make the journal REDUNDANT (rebuild-from-data = one source of
  truth) or make the flush CHEAP (append-only, already amortized) — but nobody decided.

## Scope

1. The verification: read the writer chain end to end — what survives a kill (the
   OS-buffered bytes usually do; the JVM-buffered tail does not), what the reopen
   triggers (replay? rebuild? both?), what the rebuild costs at the canonical sizes.
2. The decision matrix, recorded with the rejected alternatives: (a) the journal
   honors `durableWrites`; (b) the journal is DROPPED — the index always rebuilds
   from data (simpler, one source of truth; the startup cost measured); (c) the
   journal stays best-effort and the lossy window is DOCUMENTED as the contract.
3. The implementation per the decision + the EMBEDDING durability-matrix note.
4. The benchmark note: if the flush lands, the 82 ops/s durable shape must not crater
   (the honest before/after row).

## Out of scope

The main journals' durability (task 06 owns the WAL hardening); the index structure
itself.

## Acceptance criteria

- [ ] The writer-chain verification recorded (what a kill loses, what reopen does).
- [ ] The decision matrix recorded; the implementation or the documentation landed.
- [ ] The EMBEDDING durability matrix states the search-index guarantee explicitly.
- [ ] The estate ×3 + the quick-gate ×3 green (+ the benchmark row if the flush lands).

Estimate: ~1 session (the contract) + the implementation per the decision.

## Finding (2026-11-24, from the YAMLSTR work — task 40) — three facts for this task's design

- **The journal is written and never replayed.** `XdStorageSearchIndexJournal.readForReplay`
  has no caller in `src/main/java`; only `append` is used (`XdStorageSearchIndexResource`).
  Whatever the reopen does for the index today, it does not go through this journal's reader.
- **The reader could not replay anyway.** Its private tokenizer returns the sentinel as a
  token whose `isSentinel` flag is never set, so `readForReplay` commits no pending record and
  reports every one of them as a torn tail; and `readRecordBody` unquotes each token value a
  second time (a key that starts and ends with `'` loses both). The existing
  `XdStorageSearchIndexJournalTest` asserts nothing about a replay, which is how both stayed
  invisible.
- **Keys are user data.** They are indexed field values, so they need the line-safe string
  form; since task 40 the writer stores them through the shared rule
  (`XdStorageYamlScalar`) and the private tokenizer reads both forms — pinned by
  `XdStorageSearchIndexJournalScalarFormTest` for the WRITE side and the tokenizer only.

## References

- The self-authored evaluation 2026-11-23, §3.3.2 (the never-flushed journal)
- `XdStorageSearchIndexJournal.java` (the append path; no flush call)
- Task 06 journal-wal-txid (the main-journal durability neighbor)
- The BUG-E index restoration + `recoverInfraFromCommittedFiles` (the rebuild path)


## THE VERIFICATION (STEP 1, 2026-12-03 — the writer chain end to end)

The write chain: `append()` serializes via the emitter → `synchronized (appendLock)` →
`FileOutputStream(file, true)` — **UNBUFFERED** (no BufferedOutputStream) →
`fos.write(bytes)` → the OS page cache. Consequences, verified against the stream types:

- **A process kill (kill -9) loses NOTHING**: the bytes are in the OS page cache the
  moment `write` returns; the JVM's death cannot recall them.
- **A POWER loss (or an OS crash) may lose the tail**: without `fsync` the OS may hold
  the pages in memory indefinitely — the lossy window was **the file's whole life**
  (not a bounded tail): the journal NEVER synced, in any mode, before this task.
- **The reopen**: the search-index journal replays into the search trees
  (`readForReplay`, the searchIndexJournalWrites flag — default OFF, task 49); the
  trees are also DERIVABLE from the data fragments (the rebuild path) — the journal is
  an accelerator over a derivable structure, which is why its loss was never data loss.

## THE DECISION MATRIX (STEP 2, recorded with the rejected alternatives)

| option | what it means | verdict |
|---|---|---|
| **(a) the journal honors `durableWrites`** — the flush+fsync on the durable path, the append-only cost already amortized | the same contract as the main journals; no defaults change; the honest guarantee | **CHOSEN** |
| (b) the journal DROPPED — the index always rebuilds from data | one source of truth; but the ARCHITECTURE change (the flag removal, the rebuild-at-open cost = every open pays the cold rebuild; the derivability of the SEARCH trees separately verified) | rejected for 2.2.0 — **the STOP-POINT honored; revisit only if the durable search cost proves painful in the field** |
| (c) best-effort documented | the lossy window stays unbounded; the docs sell `durableWrites` as power-loss safety — the silently weaker search guarantee stays | rejected — the least honest |

## THE IMPLEMENTATION (STEP 3, variant (a))

- `XdStorageSearchIndexJournal.append(file, serial, records, durable)` — the new
  overload: on the durable path `flush()` + `getFD().sync()` BEFORE returning (the
  main journals' contract exactly); the legacy 3-arg form = the non-durable
  compatibility call.
- The caller (`XdStorageSearchIndexResource.appendSearchIndexJournal`) passes
  `services.getStorageConfig().isDurableWrites()` — the search-index guarantee now
  tracks the same knob as the data/index journals. The EMBEDDING durability matrix
  states it.
