---
title: "[2.2.0][READSNAP] Lazy read-snapshot capture — pay the task-40 alias-safety cost only on the first mutation"
labels: [2.2.0-train, P2, engine, performance, codegen]
status: open
---

## Summary

The 2.1.0 correctness wave made every read-register clone the pre-transaction state
(`prevSnapshot` — the task-40 canonical-aliasing net). The measured cost is **~10–33%
depending on the graph size** (the WRAPLAYER A/B, task 53's ledger — the earlier ~2×
estimate was wrong), accepted for 2.1.0 as the correctness price. This task makes the
capture **lazy**: snapshot on the FIRST mutation of the record in the transaction, not at
read — read-only transactions stop paying entirely.

## Why

- Every load currently clones; read-dominated workloads (the majority of embedder
  profiles) pay for a safety net they never trigger.
- The generated wrappers already intercept field writes — the natural capture point is
  the first wrapper setter (or the mark path), which the codegen owns.
- Task 53's ledger names this the 2.2.0 candidate explicitly ("the generated-setter lazy
  capture stays in the 2.2.0 ledger").

## The known hard part (decide inside the task, with a pin)

The **collection-getter bypass**: a mutation made through a lazily-obtained collection
handle (`getChildren().add(...)`) never touches a setter — the lazy capture would miss it
and the alias channel re-opens. The options: (a) keep the EAGER capture for collection
fields only (lazy for scalars — most of the measured win, no bypass), (b) intercept the
collection getters too (the wrapper returns a recording delegate — deeper codegen), (c)
prove the bypass is unreachable through the documented API and rely on the loud WARN
family. The design round picks ONE and pins the choice with a test that fails if the
channel re-opens (the MassFill survivor shape).

## Scope

1. The design note: the chosen option above, the capture point, what happens on
   markUpdate/markDelete when no snapshot exists yet (capture-then-mark vs veto —
   current behavior is capture-lazily-at-mark which takes the ALREADY-MUTATED state and
   is the documented residue), the codegen diff shape.
2. Implementation + the alias-safety estate as the gate: MassFillSecond survivors=0 ×3,
   the resolver/reopen suites, the resolver 5/5, the diag contract pins, the full
   quick-gate ×3.
3. Benchmark before/after: the canonical read-heavy shapes + the load shapes; regenerate
   the affected BENCHMARKS rows; CHANGELOG Changed entry.

## Out of scope

The rollback restore mechanics (fillObject stays); the W-4d memory train (task 05 owns
retention/eviction); any change to the commit-time revalidation contract.

## Acceptance criteria

- [ ] The design note with the bypass decision and its pin.
- [ ] The measured before/after on the canonical shapes (the win stated honestly — if it
      is <5% on the real shapes, REJECT the change and record why: complexity must buy
      measurable wins).
- [ ] The alias-safety estate ×3 green (survivors=0); quick-gate ×3 green.
- [ ] BENCHMARKS + CHANGELOG updated.

Estimate: ~2–3 sessions (codegen + the bypass decision + verification).

## References

- Task 53's post-release ledger (the lazy-capture entry and the residue description)
- The WRAPLAYER A/B (commit `bb22d1f`) — the 10–33% measurement
- Task 40 (the aliasing family the snapshot nets against)
- EMBEDDING § Transactions and threads (the concurrency contract the capture protects)

## THE FEASIBILITY PROBE (2026-12-03, ШАГ 1 — R-C one machine one session; the measurement gate in newReadRecord NEVER COMMITS)

| shape | clone (A) | skip (B) | delta |
|---|---|---|---|
| **scan_cold 50k** | 37 rounds | **41** | **+10.8%** |
| scan_cold 5k | 346 / 346 | 369 / 367 | +6.4% (A/B/A2/B2 interleaved) |
| search_equals 50k | 17.22M ops | 17.94M | +4.2% |
| deep-graph (100 universes ≈ 28k nodes/round) | 4488 / 4584 | 4633 | ≈ +2.1% |
| point_warm 5k (the control) | 150.9M | 153.2M | +1.5% ≈ noise ✓ |
| write_heavy 5k (the control) | 440,085 | 439,471 | −0.1% ≈ noise ✓ |

**THE FORK: (а) fires — ≥10% on a canonical shape (scan_cold 50k).** The controls behave
(the delta exists only where the clone actually fires: the cold materialization).

**THE HONEST CORRECTIONS the probe makes:**
1. The WRAPLAYER "10–33% by graph size" does NOT reproduce on the cold-load path: the
   plain clone is SHALLOW (the collection fields copy by reference — the depth does not
   multiply the cost). The historical range was measured in a different flow (the update
   diff). The honest win = the cold-materialization tax only.
2. Variant (a) as written (eager for COLLECTION FIELDS) would kill the win: BinFeas and
   most realistic entities carry collections → they would stay eager. **The design
   refines the variant: the capture moves to the FIRST of {the wrapper scalar-setter,
   the wrapper collection-GETTER, the mark path}** — all three moments PRECEDE the
   mutation they gate, so the channel is closed AT THE ACCESS POINT; a record that is
   only ever read as scalars never clones (the measured win survives), a record whose
   collection is merely TOUCHED (getGalaxies() to iterate!) captures once — the price of
   soundness, paid only by the records that open the channel.

## THE DESIGN NOTE (Шаг 3.1, committed with the implementation)

- **The capture points:** (1) the generated wrappers' setters — the codegen injects the
  capture BEFORE the field-write delegation; (2) the generated wrappers' collection
  getters — the capture BEFORE the return (the bypass channel closed at the access);
  (3) the existing mark path (`captureSnapshotIfNeeded` at markUpdate/markDelete —
  the fallback, already idempotent); (4) `captureSnapshotIfNeeded` at the read
  registration stays for the flows that mutate through the non-wrapper handles the
  engine cannot see (the defensive default). `newReadRecord` stops cloning entirely.
- **The hook:** a static `XdStorageSnapshotHook.captureBeforeMutation(Object canonical)`
  — resolves the record through the cache, calls the idempotent
  `captureSnapshotIfNeeded()`, swallows when the object is not a cached entity (a
  non-transactional context). The generated code = one static call before the delegate.
- **The fingerprint (task 08 interaction):** the wrapper FORM changes → the fingerprint
  MUST change (verified: the stale pre-generated wrappers of the old shape must be
  detected and rebuilt; the generator-version constant is bumped).
- **The retention contract (task 05):** compatible — the lazy capture means fewer pinned
  snapshot objects at rest; recorded in the note.
- **The mark residue:** unchanged for the flows that mutate before any capture point
  fired (the documented residue; the capture points above shrink its surface to the
  non-wrapper mutation channels only).
