---
title: "[2.3.0][LOADBYGET] @XdStorageLoadByGetMethod is vestigial: the generated lazy getter reads the parent's STORED child-collection, which is EMPTY by design for @XdStorageAutoSave children — plus the silent-empty answers on undeclared index names and the fragment-layout doc drift — from the solar-system example round"
labels: [2.3.0-train, engine, search, docs, agent-experience]
status: done (CORRECTED → the annotation WORKS (2026-12/08, the second round): the first verdict (vestigial/dead) = THE STALE-WRAPPER ARTIFACT — the rebuilds without `clean` kept the pre-annotation wrapper classes, the lazy never fired, the 0-moons = the artifact. After `clean package` + THE MODEL PATTERN (the children join the PARENT'S collection before the parent save — the cascade stores the child refs in the parent's record) the lazy works LIVE in all three directions: Planet.moons (the full moons with the fields in a foreign tx), Planet.star (the back-ref lazy: getStar() = the star), SolarStar.planets (after the addPlanet cascade fix). THE REAL FINDINGS that remain: (1) THE STALE-WRAPPER TRAP — the incremental builds hide the newly-annotated features silently (the docs/tooling item: the model change → clean package, or the fingerprint must cover the annotations); (2) THE COLLECTION-POPULATION CONTRACT — the children MUST join the parent's collection before the parent save (the standalone child saves leave the parent's stored collection empty → the lazy = nothing to load); (3) F-B stays: the undeclared index names answer silently empty (the engine loudness gap).)
---

## Summary

The solar-system example round (a fresh two-level FK domain: Star → Planet → Moon) tried
`@XdStorageLoadByGetMethod` on the Planet's moons collection — the annotation exists in
`annotations/`, is described in GUIDE § References between objects, has ZERO usages in the
estate, and its generated wrapper implements the lazy mechanically. The live result: **the
lazy getter always answers the parent's STORED child-collection, which the
`@XdStorageAutoSave` flow never populates** — the children are separate records; the
parent's collection field is serialized EMPTY by design. The annotation is vestigial for
the house pattern. The round also surfaced: (1) the queries against UNDECLARED index names
answer silently empty (no loudness); (2) the fragment layout (200 records per file)
contradicts the README's "one YAML file per record"; (3) a missing logback.xml floods the
console with codegen DEBUG stacks (the E6 family, scaled).

## The findings

### F-A — @XdStorageLoadByGetMethod is vestigial (P2)

The generated wrapper's `getMoons()` checks `moonsLoaded`, takes the thread-bound
transaction, and iterates `Planet.getMoons()` — the STORED collection — loading each entry.
The AutoSave flow stores the children as separate records and serializes the parent's
collection EMPTY; therefore the lazy always iterates nothing. THE OWNER'S CALLS: (a) the
lazy reads the FK REVERSE TREE instead of the stored collection (the navigation becomes
real — the E11-adjacent children-of surface); (b) the AutoSave stores the child references
in the parent's record (the refs would serve the lazy AND the E10 parity); (c) the
annotation is deprecated with the loud javadoc. The solar-system round's verdict: (b)
matches the E10 fix (the stored refs = the parity instrument) but changes the record
format; (a) = the engine-side navigation without the format change.

### F-B — the undeclared index names answer silently empty (P1)

`solar-system planets --type GAS_GIANT` through the undeclared `by_planet_type` index
returned EMPTY silently: no error, no warning, exit 0. The loudness family: the undeclared
index name must refuse (the task-manager's unknown-indexName = the loud precedent from the
76 round). The silent empty = the TME9-class concealment.

### F-C — the fragment layout vs the "one YAML per record" docs (P3)

The example README (and the quickstart's implicit promise) says one YAML file per record;
the reality = the FRAGMENT files (200 records per fragment at the fragment size 200). The
raw layer IS readable (the CANYAML canonical form), but the docs must state the fragment
layout, and the README's record-count promise fixed.

### F-D — the logback-default DEBUG flood (P3, the E6 family)

Without a logback.xml the example's console floods with the codegen DEBUG stacks
(NoSuchFieldException walks from the fingerprint machinery — the benign internals at
DEBUG). The examples carry the WARN logback.xml; the lesson: any new app = the logging
config in the first commit (the role-recipes note filed).

## The observations (the positive ledger — what worked)

- The writes/commits/reopens: the full solar data (1 star + 10 planets + 19 moons)
  survived every reopen and every process-per-command cycle.
- The name indexes: Earth/Luna lookups instant and correct.
- The FK cascade on the UPDATE path: the moon joined the planet's collection and both
  landed in one transaction (after the save→update correction — the save-vs-update
  separation caught live: the save of an existing record refuses "is exists" — the
  loudness that WORKS).
- The tools CLI on the foreign base: inspect = the counts per class; backup while-open;
  describe/export-data = the DATACLI set.
- The engine's loud refusals: the tx-free load, the null predicate, the missing
  @XdStorageObjectId, the missing star — every misuse failed LOUDLY with the message.

## Reproduce

- F-A: the solar-system example (feature/solar-system-example) — the Planet.moons +
  @XdStorageLoadByGetMethod; `moons-of Jupiter` = 0 of 4; the wrapper bytecode
  (`Planet_6957d5fSimpleWrapper.getMoons`) iterates the stored collection.
- F-B: `solar-system planets --type GAS_GIANT` (the undeclared by_planet_type) = the
  silent empty vs the loud unknown-indexName in the task-manager.
- F-C: the README "one YAML file per record" vs the fragment layout; the record files =
  `data/<Class>/<Class>-<fragment>.yaml` with the objects list inside.

Estimate: F-A ~1–2 sessions (the reverse-tree navigation = the engine work); F-B ~0.5
(loudness + the pin); F-C/D ~0.5 total.

## References

- 08 TME10–12 (the misorder detection + the 62-routing — the sibling read-path family),
  71 (the parity contract), 76/77 (the child joins), the solar-system example round
  (feature/solar-system-example), EMBEDDING § Foreign keys, GUIDE § References.
