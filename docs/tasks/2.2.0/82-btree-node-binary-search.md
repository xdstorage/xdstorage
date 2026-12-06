---
title: "[2.2.0][NODEBIN] The in-node binary search — the probe-first: the attribution gate, then the LinkedList→random-access conversion + binary search over the node keys (the maintainer's proposal, the 21-decl REOPENED by the H2H evidence)"
labels: [2.2.0-train, P2, engine, performance]
status: open (2026-12/06: filed from the maintainer's proposal «если будем использовать двоичный поиск по ключам в ноде»; the prior decl stands on record — 21: «the ArrayList-keys conversion NOT justified (the scan eliminated)» — but the NEW evidence reopens: the BENCHH2H mid-t cells ×0.77–0.96 BEHIND 2.1.5 (the regression family not fully attributed), the FK constant still ~17×, the t=500 ×9.17 unclaimed in 2.2.0's favor; the probe-first gate decides — no conversion before the attribution says the in-node compare is worth it)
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
