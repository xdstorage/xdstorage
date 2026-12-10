---
title: "[2.3.0][APPASKS] Six engine asks from three real applications — the loud tx-free-lazy refusal, the undeclared-index loudness, the multi-index per class, the unique-index flag, the null-criterion search, the engine-side bulk insert"
labels: [2.3.0-train, engine, search, api, agent-experience]
status: PARTIALLY DONE (2026-12/10): A-1 the loud tx-free-lazy refusal + A-2 the
undeclared-index loudness LANDED in 79d9d4c (the LOUDNESS round); A-3 the
multi-index per class LANDED in the IDXREPT 23 round (54e91fb7, the @Repeatable
+ the container + the repeated-only fossil fix); A-4 the unique flag, A-5 IS NULL,
A-6 the bulk insert remain open. Filed 2026-12-09 from docs/EXPERIENCE-APPS.md + EXPERIENCE-MODEL.md — every ask hit a real round: the task manager, the task board, the solar-system universe)
---

compiled experience of three real applications: the task manager, the task
board, the solar-system universe; every item hit a real round)

## Summary

Six asks from writing real applications — each one forced a workaround in the
application layer that the engine could own. Ordered by the pain.

## The items

### A-1 (P1) — the loud tx-free-lazy refusal (Q9) — **DONE, 79d9d4c**

The generated wrapper's lazy getter with NO bound transaction dies with an
internal `NullPointerException` (`markRollbackOnly` on the null tx — caught
live by `SolarUniverseModelTest`'s round). Ask: the named refusal
«the lazy access requires a bound transaction» from the wrapper; the in-tx
null-reference lazy already returns null cleanly (verified).

### A-2 (P1) — the undeclared-index-name loudness (10/F-B, promoted) — **DONE, 79d9d4c**

An undeclared index name answers silently EMPTY on some read paths — the
application loses data without knowing. Ask: the named exception
`unknown index <name> for <Class>` uniformly on ALL the read paths (the task
manager's unknown-indexName = the loud precedent from the 76 round).

### A-3 (P2) — the multi-index per class (Q1/Q2) — **DONE, the IDXREPT 23 round (54e91fb7)**

`@XdStorageObjectSearchIndex` is non-repeatable, no container. The rankings
(the ranges over radius/mass) and the enum filters (the type searches) want
their own indexes; the applications scan-and-sort today (honest at the
curated scale, O(n) regardless). Ask: either the repeatable annotation or the
composite primary (the first field + the secondary fields as the SEEK
candidates).

### A-4 (P2) — the unique-index flag (Q10)

The name indexes are non-unique: the famous names duplicate silently. The
app-side lookup-before-insert carries the guard today. Ask: the declared
`unique = true` → the commit-time duplicate veto (the FK-veto family).

### A-5 (P2) — the null-criterion search (Q3)

`IS NULL` on a back-reference: the rogues/interstellar are invisible to the FK
reverse tree by construction and to the index search (null = not indexed).
Ask: the null-criterion operator (the scan-based honest degradation with the
explain label, the SEARCH-GUIDE's fallback matrix style).

### A-6 (P3) — the engine-side bulk insert

The application batch pattern (the |-delimited catalog, one process) seeds
560 records in seconds — but each save walks the full write path. Ask:
`save(Collection, tx)` with the deferred index maintenance (the one tree
rebalance per commit instead of per record); the seeding throughput would
multiply for the big catalogs.

## Effort

A-1/A-2: the loudness family, ~0.5 each; A-3: the design round first (1 sess)
+ 2–3; A-4: ~1 (the veto plumbing exists); A-5: ~1 (the scan path exists);
A-6: the design round first (the deferred-index shape = the W-4 adjacent).

## References

- docs/EXPERIENCE-APPS.md § What is missing — the compiled asks;
- docs/EXPERIENCE-MODEL.md § What is missing — the model-side twins;
- docs/tasks/2.3.0/01 (the enum ranges), 02 (the child ranges) — the search
  completeness family;
- docs/tasks/2.3.0/10 (F-B) — the undeclared-index finding (the origin).
