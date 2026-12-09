# TX-JOURNAL-DESIGN — the transactional journal protocol: states, crash windows, recovery

The design round of 2026-12-09 (the owner's protocol proposal, discussed and
agreed in-session). No code — this document is the contract for the
implementation task ([2.3.0/19](../tasks/2.3.0/19-txjournal-protocol.md)).

## The protocol

The single append-only **transaction journal** (the coordinator log) carries the
transaction state machine. The per-resource detail entries reference the
resource operations; the state markers carry the transaction id.

```
BEGIN(tx)                      — the commit starts; the tx is "committing"
ENTRY(tx, resource, op, ...)   — every object/operation recorded with the tx id
EOF(tx)                        — all entries of the tx are written; durable
COMMITTED(tx)                  — the durable commit point
...then and only then — the base-file mutations (phase 2)
```

**The commit point = the durable EOF/COMMITTED.** The owner's refinement: the
COMMITTED marker is set immediately after the phase-1 journal flush — there is
no separate "phase-2-then-marker" window, and therefore **no state in which the
base files are partially mutated while the transaction is still "committing"**.
Phase 2 (the per-resource base application) happens only under the committed
state; an interrupted phase 2 is finished by the recovery's REDO.

## The crash windows (the proof of the protocol)

| The crash between | The journal says | The recovery |
|---|---|---|
| the entries streaming, no valid EOF | `committing`, no EOF | **DISCARD** the tail (nothing reached the bases) |
| EOF durable, before COMMITTED | `committing` + EOF | **DISCARD** (the bases are untouched by the ordering rule) |
| COMMITTED durable, the phase-2 apply interrupted | `committed` | **REDO** the entries from the journal (the idempotent re-apply finishes the interrupted apply) |
| everything applied, marker folded away | `committed` | nothing to do |

No window requires an UNDO: the ordering rule — *the base mutations stream only
after the durable COMMITTED* — makes every post-commit recovery a redo and every
pre-commit crash a discard. The end-to-begin ordering of the discarded tail is
preserved for the forensics, but no reverse application is ever needed.

## The requirements the protocol imposes

1. **The ordering discipline**: no base-file mutation of a transaction may hit
   the disk before the durable COMMITTED of that transaction. This is the
   durable form of the existing staged-write mechanism
   (`enterStagedWrite`/the two-phase publish): the protocol = its durable
   journal incarnation.
2. **The redo idempotence**: the REDO re-applies the entries — every operation
   must tolerate the re-application (the put-by-id = the last-write-wins, the
   delete-by-id = the absent-ok, the index keys = the set semantics). The
   id-block counters fold as the HIGH-WATER marks (max-seen, never increment).
3. **The marker durability**: the COMMITTED/EOF must fsync before the phase 2
   starts (in the `durableWrites(true)` mode this piggybacks on the existing
   per-commit fsync; in the default mode the protocol degrades to the honest
   best-effort — the same tier as everything else).
4. **The interleaving**: the concurrent transactions interleave their entries in
   the one journal; every entry carries the tx id, so the recovery classifies
   per transaction regardless of the interleaving.
5. **The checkpoint interaction (W-4c)**: the checkpoint folds the COMMITTED
   state into the base files and truncates the journal only up to the last
   COMMITTED marker; a `committing` transaction on the same journal blocks the
   fold past it (or the checkpoint takes the next journal generation).

## The design decisions (resolved in this round)

- **The undo vs the redo**: the REDO-only recovery (the variant A) — the
  discard for the pre-commit crashes, the idempotent redo for the
  post-commit interruptions. NO before-images. The owner's word: «после
  первой фазы уже всё записано, так что можно смело ставить committed».
- **The one coordinator journal**: the transaction state machine lives in ONE
  journal; the per-resource detail stays in the per-resource records
  referenced by the entries. The per-resource journals keep their formats
  (W-4b's search-key records gain the tx grouping).
- **No mid-apply committing window**: the COMMITTED = right after the phase-1
  flush (the owner's refinement — it removes the undo requirement entirely).

## The interactions with the landed machinery

- **W-4b (the search-key logical-op journal)**: the search entries join the
  tx grouping; the replay honors the state machine.
- **W-4c (the checkpoint)**: folds only up to the last COMMITTED.
- **The staged writes / the two-phase publish**: the phase-2 base application
  becomes the REDO-replayable; the staged-write mechanism stays the in-memory
  vehicle, the journal = its durable shadow.
- **MVCC / first-committer-wins**: the recovery runs at the open, before the
  first transaction — no conflicts by construction.
- **`durableWrites=false`**: the protocol degrades honestly (the markers are
  best-effort; the power-loss tier is unchanged — P2-2's documentation).
- **The legacy journals** (the pre-marker format): the legacy-replay path;
  the format version in the journal header.
- **PORTREL / the resource ids**: unaffected.

## The implementation sketch (the next task, not this round)

The journal format v2 (the state markers + the tx-id entries); the recovery
pass = the scan classifying per tx (the committed → redo, the rest → discard);
the checkpoint fold bound to the last COMMITTED; the legacy replay for the
v1 journals. The open items for the implementation round: the journal
generation rollover (the size), the concurrent-transaction commit ordering
(the one COMMITTED fsync per tx, the piggyback batching under load), the
recovery self-test pins (the crash-window matrix as the parameterized test).

## References

- The owner's protocol proposal + the agreement (2026-12-09, in-session);
- docs/analysis/DURABILITY_IMPLEMENTATION_PLAN.md § P0-2 (W-4b), P3-1 (the
  cross-process coordination — the sibling, still open);
- docs/tasks/2.3.0/19 — the implementation task;
- docs/tasks/2.2.0/48 (SRCHJNL), 2.1.0/48 (W-4c), EMBEDDING § the durability;
- docs/EXPERIENCE-DIRECT.md — the failure drills (the raw tier).
