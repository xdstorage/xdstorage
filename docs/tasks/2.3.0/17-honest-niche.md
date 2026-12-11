---
title: "[2.3.0][HONESTNICHE] The sweet-spot positioning — where XdStorage wins, stated and served: the human-scale datasets, the DECISION-GUIDE measured boundaries, the defaults audited to the sweet-spot profile"
labels: [2.3.0-train, docs, performance, positioning]
status: done (2026-12-11, main): the DECISION-GUIDE sweet-spot section LANDED —
the decision table (14 measured / 6 unmeasured cells, every cell citing its
BENCHMARKS source), the anti-features «What it is NOT for» LANDED, the defaults
audit: fragment size 128: KEPT — the read cells sit inside the sweep's ±10%
plateau at the sweet-spot N while the smaller files are the reviewability
feature; journalWrites=true: KEPT — the measured-faster arm (10,039 vs 3,271
tx/s fresh) and the crash-semantics feature at once; id-index Hash t=500: KEPT —
the point-lookup profile defines the window, the t-sweep deltas are sub-noise
(42 vs 60 µs/op coldFind), the knobs stay opt-in — the README honest blurb +
the BENCHMARKS<->DECISION-GUIDE<->MODEL-GUIDE cross-links. No code changed.
Gates: mvn -q clean package green (docs-only); the link sweep across the five
changed documents (every file + section anchor resolves); git diff --stat =
the five documents only.
---

## Summary

The engine will not beat the binary stores on the hot paths — and should not
try. The useful statement is WHERE it wins, backed by the numbers, and the
tuning serving that window:

- **The sweet spot: the human-scale datasets** (1..10⁵ records per class),
  the human-speed access (the CLI, the GUI, the agent reads), the
  reviewability and the repairability as the features, not the accidents;
- the README/DECISION-GUIDE gains the explicit «the sweet spot» section with
  the measured boundaries (the cold reads, the fragment sizes, the FK costs —
  the BENCHMARKS data reshaped as the DECISION table: «your N per class, your
  read pattern → the expected costs»);
- the tuning defaults serve the sweet spot first (the fragment size, the
  journalWrites, the id-index type per the MODEL-GUIDE matrix);
- the anti-features documented equally loudly: the million-record hot writes,
  the binary interop, the network access (that is the sidecar's job, task 13).

## Why

The honest benchmarks already draw this picture (BENCHMARKS/H2H); the
positioning turns the honesty into the adoption filter: the right users
arrive, the wrong users leave early — both better than the vague «embedded
database» claim against SQLite.

## Effort

~0.5 session: the DECISION-GUIDE section + the BENCHMARKS cross-links; the
defaults audit (the fragments/the journal) against the sweet-spot profile.

## References

- docs/BENCHMARKS.md + BENCHMARKS-HISTORY.md — the honest numbers;
- docs/DECISION-GUIDE.md — the decision document to extend;
- docs/EXPERIENCE-APPS.md — the application-side expectations.
