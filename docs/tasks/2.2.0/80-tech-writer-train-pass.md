---
title: "[2.2.0][WRITE220] The technical writer's train pass — the full 2.2.0 sweep: the fixes ledger, the features ledger, the fresh numbers, the search docs completion, the docs audit, the trees/fragments recommendations"
labels: [2.2.0-train, P1, docs, release-prep]
status: open (2026-12/06: filed from the maintainer's demand — «масштабная задача для технического писателя» over the six points: the notes sweep / the fixes fixed / the features fixed / the perf re-measured / the search docs supplemented / everything else audited / the new trees-and-fragments recommendations. ABSORBS the writer-pass remainders of 11 (the announcement prose) and 58 (the AGENTS-GUIDE writer pass) — those close with this task. CONSUMES task 79 (the fresh numbers — run it FIRST))
---

## Summary

The 2.2.0 train landed ~45 tasks across six weeks; the records live in 65+ task
files, five guides (EMBEDDING, GUIDE, AGENTS-GUIDE, SEARCH-GUIDE, DECISION-GUIDE),
BENCHMARKS, PERFORMANCE-RECOMMENDATIONS, FLAKY, the CHANGELOG and the announcement
notes. The pre-release writer pass: walk ALL of it, and produce the coherent,
honest, current documentation set a reader needs for 2.2.0. The phases follow the
maintainer's six points.

## The phases (the maintainer's points 0–6)

**Phase 0 — the sweep (point 0).** Read every docs/tasks/2.2.0/*.md + the docs
estate + the announcement notes; produce the inventory (what is recorded where)
and THE DRIFT LIST: the stale claims, the stale numbers, the dead/stale cross-refs,
the today-shape notes that later rounds invalidated (e.g., the guide's pre-73/76
enum wording, the pre-EXSURF error-flow text), the fixes mentioned in task files
but absent from the CHANGELOG.

**Phase 1 — the fixes ledger (point 1).** The definitive Fixed list for 2.2.0:
every defect fixed (the snapshot race, the ThreadLocal leak, the child-join
dropped/stale, the enum criteria, the exception-surface violations, the
reopen-cycle durability, the torn-tree recovery family, the search rebuild, the
journal replay defects...), each cross-checked task-file ↔ CHANGELOG [Unreleased]
↔ the announcement notes; the holes filled (the 62/63r2 incident = the method:
NEVER trust the CHANGELOG as complete).

**Phase 2 — the features ledger (point 2).** The definitive Added list: the
child-search join (+ the propagation), the enum contract (EQUALS/IN both forms,
the loud ranges), the exception-surface guarantee, the search rebuild self-heal,
CANYAML canonical form, PORTREL tails-only paths, TOOLSCLI shaded jar + the tools
modules published to Central (three artifacts), the agent facade + the trust
boundary surface (trustedClasses), the MVCC posture, READSNAP, the id-set
observer, the metrics surface, the record-monitor/budget config — each with the
user-facing one-paragraph story + the doc pointer.

**Phase 3 — the fresh numbers (point 3).** Task 79's set → everywhere the docs
cite performance: BENCHMARKS rows, EMBEDDING claims, GUIDE/AGENTS-GUIDE mentions,
the announcement. Every number = from the fresh run with the evidence-dir pointer;
the stale-numbers list fixed (the honest note where a recorded claim moved).

**Phase 4 — the search docs completion (point 4).** SEARCH-GUIDE + EMBEDDING's
search story vs the LANDED semantics: the child join section (the flattened-copy
model, the propagation contract), the enum contract post-73/76, the exception
surface post-78, the MVCC posture, the rebuild/self-heal, the FK-vs-join
disambiguation — verify each, supplement the gaps, kill the today-shape notes the
fixes invalidated.

**Phase 5 — the everything-else audit (point 5).** EMBEDDING, GUIDE,
AGENTS-GUIDE, DECISION-GUIDE, PERFORMANCE-RECOMMENDATIONS, FLAKY, MASTER-PLAN,
README: the drift zero (the quickstart, the recipes, the recovery stories vs the
landed rebuilds, the trust model, the CLI catalog), the cross-links, 58's writer
pass closes here, 11's announcement notes complete here (the announcement = the
final deliverable: the fixes + the features + the numbers + the guide pointers).

**Phase 6 — the trees/fragments recommendations (point 6).** From 79's
(t-parameter × fragment-size) sweep + the round findings (the leafscan cascade
economics, the endoftrain/68 LEDGERs): rewrite the tuning recommendations
(PERFORMANCE-RECOMMENDATIONS + the BENCHMARKS guidance section) with the fresh
numbers — the tree t guidance, the fragment-size guidance, the cascade sizing;
every recommendation cites its sweep cell.

## The house rules for the writer

English (the repo docs language); plain explanations before internals; every
number cites its evidence dir; NO over-claims (the honest floors stated as floors);
the self-authored labeling (the honesty sweep convention); the guides' examples
must match the runner/golden fixtures (no prose-only code — if an example cannot
run, it does not ship).

## Acceptance criteria

- [ ] The drift list committed (the inventory + every stale claim found → fixed or
      filed).
- [ ] The CHANGELOG [Unreleased] complete vs the task files (the fixes + the
      features; the holes filled).
- [ ] Every performance citation in the docs = the fresh 79 number with the
      evidence pointer.
- [ ] SEARCH-GUIDE/EMBEDDING complete vs the landed semantics (phase 4's checklist
      green).
- [ ] PERFORMANCE-RECOMMENDATIONS + BENCHMARKS guidance rewritten from 79's sweep
      (phase 6).
- [ ] The announcement notes complete (11 closes); AGENTS-GUIDE writer pass done
      (58 closes); both statuses flipped.
- [ ] The suite ×1 green (docs-only — the runner/golden fixtures untouched; if an
      example change was needed, the runner updated in the same commit).

Estimate: ~2–3 sessions (after 79).

## References

- Task 79 (the fresh numbers — THE dependency, run first), 11 (the announcement
  notes — closes here), 58 (the AGENTS-GUIDE writer pass — closes here), 27/68
  (the LEDGER method), the docs estate (the phase-0 list), the CHANGELOG incident
  (the techdebt round's placement fix — the method: the task-files cross-check).
