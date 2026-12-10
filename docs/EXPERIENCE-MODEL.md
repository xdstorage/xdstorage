# EXPERIENCE-MODEL — the data-model definition: what works, what surprises, what to do about it

The practitioner's account of modeling for XdStorage, compiled from the real
application rounds (the task manager with 147 real tasks, the task board, the
solar-system universe with 560 records across 13 classes, the two-level and
five-level FK chains). Every claim verified live; the pins named where they
exist. The companion documents: [EXPERIENCE-APPS](EXPERIENCE-APPS.md) (the
service-layer side), [EXPERIENCE-DIRECT](EXPERIENCE-DIRECT.md) (the raw-folder
side), [EXPERIENCE-TOOLS](EXPERIENCE-TOOLS.md) (the tools side). The reference
manual: [GUIDE](GUIDE.md); the deep model companion: [MODEL-GUIDE](MODEL-GUIDE.md).

## What is convenient

- **The model is the code.** Plain JavaBeans + nine annotations; no XML, no
  schema files, no migration scripts for the ordinary field changes — the class
  IS the schema, and it reads back as human-readable YAML on disk.
- **The relation = one annotation pair.** `@XdStorageAutoSave` on the parent's
  collection + `@XdStorageParentObject` on the child's back-reference buys the
  cascade upsert, the FK trees and the three deletion vetoes in one declaration.
- **The cascade upsert is genuine**: a child with `id=null` inserts, a child
  with a set id updates — one call path for both the create and the link flows
  (pinned by `XdStorageAutoSaveCascadeTest` and verified with a pre-existing
  standalone child).
- **The ids are a non-problem**: the engine generates (Hi-Lo for `Long`,
  UUID for `String`), backfills the SAME instance on save, and never overwrites
  an app-assigned id.
- **The enums ride as name-strings** — `PlanetType.GAS_GIANT` reads back as
  `GAS_GIANT` in the YAML; the add-a-value evolution is a non-event.
- **The plain `Double` fields carry heavy freight for free**: adding
  `meanLongitudeDeg`/`inclinationDeg` to the planets and `galacticX/Y/ZKly` to
  the stars made the whole base 3D-renderable with zero ceremony — the schema
  absorbed a new dimension as three nullable fields.
- **The storage policies per class**: the fragments (the default choice), the
  single-object (the galaxy), the embedded (the black hole inside the galaxy's
  own file) — each with a clear niche.

## What surprised us (each cost a session once)

1. **The parent object is filled by the APPLICATION — the engine never sets it.**
   After the collection-link flow `child.getParent()` legitimately returns null
   until the app sets the back-reference itself. Confirmed by the owner as
   by-design. Not a defect — but nobody guesses it up front
   (`MoonPlanetReferenceLoadTest`).
2. **Search indexes are repeatable now** (IDXREPT 2.3.0/23, 2026-12/10) —
   `@XdStorageObjectSearchIndex` may be declared several times per class, one
   primary lookup each (was: one index per class, everything else filtered
   client-side — the old constraint that shaped many of the workarounds in
   this doc).
3. **A getter without a setter is silently dropped from persistence** — a
   metadata WARN only, the field never round-trips. Audit the accessors once
   per model; the Lombok-generated pairs count.
4. **The default policy is EMBEDDED** (`StoreWithParentObject`) — a top-level
   entity that forgets its `@XdStorageObjectPolicy` disappears as an
   independently addressable class.
5. **`save` and `update` are disjoint** — the save of an existing record refuses
   loudly («is exists»). The graph flows route through the parent's `update`
   with the children in the annotated collections.
6. **The references come back as shells** — the id set, the fields at their
   defaults; `storage.load(reference, tx)` hydrates THE SAME instance in place.
   `child.getParent().getName()` without the hydration = null, silently.
7. **The enum semantics**: the stored keys live in name-string ALPHABETICAL
   order (never the declaration order); `EQUALS` answers both the constant and
   the name-string; the RANGES are refused loudly (the explicit-order API is
   the 2.3.0 design, task 01). The constant renames break the stored values —
   treat the enum constants as immutable names.
8. **`java.time` beyond `Instant`/`LocalDate`/`LocalDateTime`/`Duration` are
   beans to the engine** and do not round-trip as fields — store
   `String`/`Instant` instead.
9. **The tx-free lazy getter crashes with an internal NPE** (the generated
   wrapper, no bound transaction) instead of a loud refusal — the engine
   finding Q9. The app-side cure: the filter runs IN-TX. The in-tx lazy on a
   null reference returns null cleanly.
10. **An undeclared index name answers silently empty** on some read paths
    (task 2.3.0/10 F-B) — validate the index names in the service layer.
11. **Any annotation change needs a CLEAN rebuild** — the incremental builds
    keep the pre-annotation wrapper classes serving silently (this cost a whole
    false «the annotation is vestigial» verdict once).

## The recipes

**The minimal entity checklist** (all verified; the full version in
MODEL-GUIDE § 16): top-level class; a no-arg constructor; a getter+setter for
every field including the id; `@XdStorageObjectPolicy(StoreAsClassObjects)`;
`@XdStorageObjectId` on a `Long`/`Integer`/`String`; exactly one
`@XdStorageObjectSearchIndex` with the dominant equality field FIRST; the
relations = the pair of annotations on BOTH sides; a `logback.xml` in the
application from the first commit.

**The create-or-link flow** (the one pattern that never betrayed us):
```java
child.setParent(parent);              // the FK edge — the app sets it, the engine never does
parent.getChildren().add(child);      // the stored-collection side
storage.update(parent, tx);           // ONE tx: the cascade upserts (insert or update by id)
```
A child may even be saved standalone first (the null back-reference is legal)
and linked later across transactions — pinned by `SolarCrossTxLinkTest`.

**The removal cycle** (no cascade-delete by design):
remove from the collection → `update(parent)` → `delete(child)`.

**The id-index choice**: the UUID `String` ids → Hash (the random keys are
BTree poison); the sequential `Long` point-lookup hubs → Hash (the O(1) FK
hydration); the mass class → BTree t=64 (the bulk inserts, the ordered walks).
A node = one file on disk; t=64 = the measured optimum; below 8 = pathological.

**The model-change ritual**: `mvn clean package` after ANY annotation touch —
the stale wrappers lie silently otherwise.

## What is missing (the asks, filed)

- The multi-index per class (the repeatable annotation or the composite
  primary) — MODEL-QUESTIONS Q1/Q2;
- The unique-index flag + the commit-time duplicate veto — Q10;
- The null-criterion search (`IS NULL` for the back-references) — Q3;
- The enum range API — tasks/2.3.0/01;
- The public children-of navigation over the FK trees — E11, tasks/2.3.0/08;
- The loud tx-free-lazy refusal instead of the internal NPE — Q9,
  tasks/2.3.0/12.
