---
title: "[2.2.0][NODEBIN] The in-node binary search — the probe-first: the attribution gate, then the LinkedList→random-access conversion + binary search over the node keys (the maintainer's proposal, the 21-decl REOPENED by the H2H evidence)"
labels: [2.2.0-train, P2, engine, performance]
status: done (done-negative (2026-12/06, feature/2.2.0-nodebin, probe-only — NO code touched: the attribution gate = DECIDED NEGATIVE; the in-node key compare across ALL FOUR walls = 0.00–0.86% of the wall, far below the 5% floor; the conversion ARCHIVED with the numbers — the 63-round-1 precedent; the REAL leaves the probe surfaced: the search = the fetch/materialization machinery (the CHM registry ~19%, the clock ~4–12%, the String inflate), the FK cascade = THE SERIALIZATION (the writer 24.6% + the AQS locks 17.2% + the SB 12.5%), the mid-t inserts = THE FILE SYSTEM (rename/open/write/xstat) + the JIT/GC; the bonus lead: LinkedList.toArray 1.3–7.1% everywhere = the R-56 snapshot materialization cost — the 2.3.0 pool candidate, NOT the binary-search one))
---
---

## Summary

The maintainer's proposal: binary search for keys within a B+tree node. The honest
context: the node keys live in a **LinkedList** today (the 21 leafscan round's
ListIterator choreography) — binary search is meaningless on a linked list, so the
proposal = **the keys container conversion (random access) + binary search** on the
seek and the insert-position discovery. That exact conversion was evaluated and
DECLINED in 21 («the scan eliminated — the conversion not justified»). This task
REOPENS it probe-first: the fresh H2H evidence changed the picture (the mid-t
regression, the 17× FK constant, the t=500 unclaimed ×9.17), and the decision now
belongs to the attribution numbers, not to the idea.

## Why it might pay now

- **The seek path**: at the recommended t=128 a node holds ~256 keys — the linear
  in-node walk ≈ 128 compares/level vs binary ≈ 8; at t=500 ≈ 1000 vs 10. The
  search walls grew ×1.9–3.0 in the H2H — the seek is a product-story path.
- **The FK constant ~17×**: the FK-tree maintenance on the write path is the
  engine's biggest overhead; if the in-node compare is a measurable share of it,
  the conversion cuts the constant.
- **The mid-t H2H regression (×0.77–0.96 behind 2.1.5)** is not fully attributed
  (the CANYAML+proxy triage named, the in-node compare not excluded).
- **The t-optimum may shift UP**: bigger t gets cheaper per level with binary
  search — the tuning recommendation (t=128) could move, a free second win.

## The honest barriers

The conversion touches EVERY tree operation (the insert position, the seek, the
splits, the remove, the iterator walks); the R-43 list-monitor discipline
(NODESNAP: the iterator ops on the monitored lists = the RAW mutations — the
conversion MUST keep the monitor at every mutation site + the cloner); the MVCC
clone path; the node serialization; the 21-era parity choreography (the ==key
insert-before-lower, the unique veto, the payload-sorted chain) must survive
EXACTLY — the leafscan's parity net (×5 pins) is the template and the guard.

## Scope

1. **PHASE 0 — the attribution probe (~0.5 session, THE GATE)**: profile the
   in-node key-compare share on the three target walls — search_equals, FK
   cascadeSave (the 17× constant), and the H2H mid-t cells (t=16/32/64 vs the
   2.1.5 numbers) — the JFR/java-profiler method, one scenario per JVM,
   foreground. The verdicts recorded in this file: **<5% on t=128 AND invisible in
   the FK constant → DONE-NEGATIVE** (the idea archived with the numbers — the
   63-round-1 precedent), **≥10% on any target wall → the design+impl proceeds**.
2. **The design note** (if the gate opens): the container conversion (the index
   math replaces the ListIterator choreography — the insert-position binary
   discovery + the previous()/add() equivalent), the monitor at every mutation,
   the cloner path, the split/remove, the serialization implications.
3. **The parity net FIRST** (the 21 template, red-before where the conversion
   changes behavior): the shuffled-order duplicate inserts = the payload-sorted
   chain at t=500 AND t=8; the ==key insert-before-lower; the unique veto; the
   ascending bulk. The pin must drive the DEFECT's path (the descending payloads —
   NODESNAP's lesson: the ascending inserts hide the defect).
4. **The implementation** (behind the green gate + the green parity net): the
   conversion + binary search on the seek and the insert; the full suite ×3.
5. **The measurement**: the A/B on the SAME walls (search_equals, the FK cells,
   the mid-t cells) + **the t-sweep re-run** (the optimum-shift check — the
   recommendation may move above t=128).
6. **The docs**: BENCHMARKS (the walls + the sweep if moved),
   PERFORMANCE-RECOMMENDATIONS (the t guidance if shifted), the CHANGELOG.

## Out of scope

The B3 lock striping (13-item-3); the node serialization format change; the
off-heap keys; the FK reverse-tree path (untouched unless the probe implicates it).

## Acceptance criteria

- [ ] The probe verdict recorded WITH the numbers (the attribution table per wall)
      — either the done-negative close or the gate-open note.
- [ ] If open: the parity net green before AND after the conversion (the pins
      listed); the monitor discipline verified (the NODESNAP family green).
- [ ] The A/B deltas on the same walls (the honest numbers; a regression = the
      STOP-triage, not a quiet row).
- [ ] The t-sweep re-run + the guidance update if the optimum moved.
- [ ] The full suite ×3; the status flipped.

Estimate: probe ~0.5 session; the design+impl ~2–3 sessions if the gate opens.

## References

- Task 21 (the leafscan — the choreography template, the prior decl, the after-
  profile: the serialization 42.7% + the AQS 19.8% — the in-node compare was NOT
  the dominant leaf then), NODESNAP 66 (the monitor discipline), BENCHH2H 81 (the
  mid-t regression + the t=500 ×9.17 + the sweeps), BENCH220 79 (the t=128
  recommendation, the sweeps), the java-profiler skill.

---

## PHASE 0 — THE ATTRIBUTION RESULT (2026-12/06, feature/2.2.0-nodebin): DONE-NEGATIVE

**The verdict: THE GATE IS CLOSED.** The in-node key compare is invisible on every
target wall — the conversion would shave fractions of a percent while touching every
tree operation (the barriers section stands). The idea is ARCHIVED with the numbers
below (the 63-round-1 precedent: the honest negative, recorded, not a quiet drop).

### The probe method

async-profiler 4.4 `ctimer` (the clock-based mode — the perf_events are locked,
paranoid=4; the JFR method-sampling was tried FIRST and STARVED: the burn control
passed (1186 samples on a known-hot loop) but the engine walls sampled at
~1.5/s — 25 samples per 16s run — the safepoint-biased sampling misses the tight
non-allocating engine loops; the asprof ctimer = not safepoint-biased, delivered
2072–7288 samples per wall). One scenario per JVM, foreground, the 2ms interval.

### The attribution table (the in-node key-compare share, inclusive)

| Wall | The samples | compareMixedKeys | compareTo | compareTo+values+mixed | The node find/descent | The REAL top leaves |
|---|---|---|---|---|---|---|
| search_equals @5k | 2072 | 0.00% | 0.00% | **0.00%** | 3.35% | clock 12%, CHM get/put/cif 18.6%, LinkedList.toArray 7.1%, getClassInfo+reflection 9.1%, String inflate 2.2% |
| search_equals @50k | ~2000 | 0.00% | 0.44% | **0.55%** | 4.41% | GC trim 6.0%, clock 4.3%, node.find 4.3%, AQS 3.3%, write+rename 5.2%, CHM 2.4% |
| FK cascadeSave c10@1k | 855 | 0.00% | 0.00% | **0.00%** | (node.find 2.5% self) | **the serialization: BufferedWriter 24.6%, AQS 17.2%, SB 12.5%, toArray 5.7%, isSimpleType 5.6%** |
| mid-t inserts (t=2–500) | 7288 | 0.00% | 0.86% | **0.86%** | 0.13% | **the file system: rename 2.45%, open 2.20%, write 1.09%, xstat 1.43%; the JIT 1.2–1.9%; the GC 2.3%; toArray 1.28%** |

### The verdict math

The floor = 5% on t=128-equivalent (the search walls) AND the visibility in the FK
constant. The measured: **0.00–0.86% everywhere** — an order of magnitude below the
floor. The binary search's theoretical gain (the 128 compares → 8 per level) applies
to a leaf that costs less than 1% of the wall — the conversion cannot pay for
touching every tree operation (the barriers stand).

### What the probe surfaced INSTEAD (the honest bonus — the real leaves, the pool leads)

1. **search_equals**: the wall = the FETCH/materialization machinery — the CHM
   (the registry/service lookups) ~18.6%, `__vdso_clock_gettime` 4.3–12% (the
   per-call timestamp), `getClassInfo`+`Class.reflectionData` ~9.1%, the String
   inflate ~2.2%. The tree walk = 3.35–4.41% total. The per-call facade machinery
   = the optimization surface (the C1-cache-style memoization candidate).
2. **FK cascadeSave**: the wall = THE SERIALIZATION of the cascade records —
   BufferedWriter 24.6%, AQS signalNext 17.2% (the locks), SB ensureCapacity 12.5%,
   isSimpleType 5.6%. The 17× constant = the write-side cost, not the tree.
3. **The mid-t inserts**: the wall = THE FILE SYSTEM — rename 2.45%, open 2.20%,
   write 1.09%, xstat 1.43% (the atomic-file write pattern) + the JIT compile
   1.2–1.9% + the GC 2.3%. The insert-position discovery = 0.13%.
4. **The bonus lead**: `LinkedList.toArray` = 1.3–7.1% on EVERY wall (the R-56
   snapshot materialization) — a REAL cost, but the fix = the snapshot strategy,
   not the binary search (the snapshot copies the list regardless of the search
   algorithm). → the 2.3.0 pool.

### The decision

The 21-round decl STANDS, now with the numbers. No conversion, no parity net
needed (nothing changed behavior). The pool leads above go to the 2.3.0 inventory
(the attribution = the deliverable; the fixes = the separate rounds).
