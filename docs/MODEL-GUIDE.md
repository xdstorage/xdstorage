# MODEL-GUIDE — building data models: the contracts, the nuances, the traps

This is the practitioner's companion to [GUIDE.md](GUIDE.md) § Defining the data model.
GUIDE explains what the annotations **do**; this guide compiles what the examples taught us
about how the models **behave** — every claim below was verified live during the dogfooding
rounds (the task-manager, the task-board and the solar-system examples), and the pins that
hold each contract are named. Read this before writing your first entity, and again before
your first two-level relation.

Worked domain throughout: the solar-system example (`examples/solar-system`) —
`SolarStar → Planet → Moon`, a two-level FK chain with an enum field, a name index, the
lazy getters and the cross-transaction linking.

---

## 1. The mental model

An XdStorage model is three things at once, and each one has its own rules:

1. **A JavaBean** — plain getters and setters; the engine reads the class structure once
   and caches the metadata.
2. **An annotated schema** — the nine `io.github.xdstorage.annotations` annotations decide
   identity, storage shape, relations and indexes.
3. **A wrapped runtime type** — a wrapper class per entity (generated at build time, or
   compiled at runtime) intercepts the getters and implements the lazy loading. **The
   wrapper, not your class, is what the storage hands back on load.** § 11 has the
   consequence.

On disk the data is human-readable YAML — one record is a mapping of the field names to
their text forms — but records are packed into **class fragments** (§ 12), not one file per
record.

The engine keeps TWO sources of truth for every parent→child relation, and keeping them
distinct in your head is the single most important idea in this guide:

- **the stored collection** — the parent's own record serializes the child **references**
  (the ids) inside the collection field;
- **the FK trees** — the front tree (parent id → child ids) and the reverse tree
  (child id → parent id), maintained automatically when the relation is declared with the
  annotation pair (§ 5.2).

Loads fill the collection from the **stored field**; the trees enforce integrity (the
vetoes) and populate the child's back-reference. The tree-side "children of P" navigation
as a public API is the 2.3.0 design (E11); today the application navigates through the
stored references (§ 8).

---

## 2. The minimal entity — what must hold

```java
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_ship_name", indexFieldNames = {"name"})
public class Ship {

    @XdStorageObjectId
    private Long id;

    private String name;
    private double tonnage;

    public Ship() {}                       // a no-arg constructor
    // a getter AND a setter for every persisted field, including the id
}
```

The hard rules — violating any of them fails fast except where marked:

- **top-level class only** — nested/inner/anonymous classes cannot get wrappers on JDK 9+;
- **`@XdStorageObjectId` on the id field** — a class without it is refused loudly
  («the class must have identifier field @XdStorageObjectId»); the id needs both accessors;
- **every persisted field has a getter and a setter** — a getter without a setter is
  **silently dropped** from persistence (a metadata WARN, the value never round-trips).
  Lombok-generated accessors count as present; hand-mutated collections without a setter
  do not. This is the most silent failure mode in the engine — audit it once per model;
- **declare a storage policy** — the default is `StoreWithParentObject` (embedded): a
  top-level entity that forgets the annotation becomes an embedded type and effectively
  disappears as an independently addressable class;
- the field types come from the simple-types table (GUIDE § Field types). The
  `java.time` types beyond `Instant`/`LocalDate`/`LocalDateTime`/`Duration` are beans to
  the engine and **do not round-trip** — store `String`/`Instant` instead.

## 3. The annotations, one by one

| Annotation | On | What it does | The nuance that costs a session |
|---|---|---|---|
| `@XdStorageObjectPolicy` | class | the storage shape | the default embeds; top-level entities must opt out explicitly |
| `@XdStorageObjectId` | field | marks the id | `Long`/`Integer`/`String`; a `String` id still requires the annotation — the message names it |
| `@XdStorageObjectIdIndexType` | class | the id index's physical type | `Hash` (default) for point lookups; `BTree` for ordered ids and ~2× bulk inserts |
| `@XdStorageObjectSearchIndex` | class | a named secondary index | **repeatable** — several indexes per class, one primary lookup each; `indexName` is unique per class (§ 9) |
| `@XdStorageObjectChildSearchIndex` | inside the search index | attaches child-class indexes | `childFieldName` is on THIS class, `childClassIndexName` is declared on the child |
| `@XdStorageObjectFieldProperties` | field | the length, the id generator | the reopen burns the unused Hi-Lo batch remainder (≤ batch−1 ids) — cosmetic |
| `@XdStorageAutoSave` | parent's field | the cascade upsert | the cascade is NOT a delete-cascade and NOT a collection-population service (§ 6) |
| `@XdStorageParentObject` | child's field | the back-reference + the FK participation | **nullable at save is legal** (§ 7); without it the relation does not exist for the FK engine at all |
| `@XdStorageLoadByGetMethod` | child-collection field or back-ref | the lazy getter | fires only through the **generated wrapper's** getter, needs the thread-bound tx (§ 8); **the stale-wrapper trap** (§ 11) |

`@XdStorageObject` does **not exist**. Neither does a repeatable/container form of the
search index. If a snippet on the internet shows either, it is not this engine.

## 4. Identity: ids, generation, upsert

- The generated ids (the default `DATABASE_GENERATOR`) backfill **the same instance** you
  saved — after `save()` returns, `entity.getId()` is the persisted id, inside the same
  transaction and after the commit.
- An app-assigned (non-null) id is never overwritten.
- **`save` and `update` are disjoint.** `save` of an already-existing record refuses loudly
  («is exists»); `update` of a non-existent one fails as well. The one method that takes
  both is the cascade (§ 5.2): it is a genuine **upsert** by id — id `null` inserts, a set
  id updates if the index knows it and inserts otherwise. This is pinned by
  `XdStorageAutoSaveCascadeTest` and was verified live with a pre-existing standalone child
  linked through a parent update (the cross-tx test, § 7).
- Practical consequence: a service method that may receive both new and existing graphs
  routes through the parent's `update` with the children in the annotated collections —
  never a hand-rolled `if (exists) update else save` around a whole graph.

## 5. Relations: the three shapes

### 5.1 Embedded — `StoreWithParentObject`

The child lives inside the parent's record and dies with it. No independent id lookups, no
FK machinery, no vetoes. Choose it for value-like children (address lines, order lines you
never query independently). A `@XdStorageAutoSave` field over an embedded element class is
a no-op with a metadata WARN — the child is already in the parent's file.

### 5.2 Independent children — the annotation pair

`@XdStorageAutoSave` on the parent's collection field + `@XdStorageParentObject` on the
child's back-reference. This buys, per relation:

- the cascade upsert in the parent's transaction (triggers, observers, id generation and
  rollback behave exactly as for explicit saves);
- the FK trees (front + reverse), maintained in the same transaction;
- the three commit-time vetoes, each a hard failure with the commit rolled back and no
  partial state: a duplicate (parent, child) pair; deleting a child whose parent still
  references it; deleting a parent that still has live children.

The legal "remove a child" cycle — there is **no cascade-delete** by design:

```
parent.getChildren().remove(child);
storage.update(parent, tx);      // the parent's stored collection loses the ref
storage.delete(child, tx);       // then the child record goes
```

Writing both sides of the relation is the application's job; the engine maintains neither
side for you at save time:

- the child must **join the parent's collection** (§ 6 — the central contract);
- the child's back-reference stays **whatever you set it to** — the cascade does not
  auto-fill it (§ 7, the verified observation).

### 5.3 Loose references — a plain field of another entity type

A field of an entity type without `@XdStorageAutoSave` stores a reference, no cascade, no
FK trees, no vetoes. Fine for "points at" links that you manage by hand; the target's
existence is not checked.

## 6. The collection-population contract — the central trap

**A child that never joined the parent's collection is invisible to the parent's reads.**

The load fills the parent's collection from the parent's **stored record** (§ 1). A child
saved standalone — `save(child, tx)` with the back-reference set, but without being added
to the parent's collection — persists fine, the FK trees even get their edge, but the
parent's stored collection does not have the reference, so:

- `parent.getChildren()` after a load = without that child;
- the lazy getter (`@XdStorageLoadByGetMethod`) iterates the stored collection = nothing
  to load;
- the "navigate the collection then load each by id" pattern (§ 8) misses it.

The write pattern that keeps both sides consistent (verified across the task-manager and
the solar-system examples):

```java
child.setParent(parent);                 // the FK edge, if you navigate child → parent
parent.getChildren().add(child);         // the stored-collection side
storage.update(parent, tx);              // ONE transaction: the cascade upserts the child
                                         // AND serializes the reference into the parent's record
```

Note `update`, not `save` — the parent usually already exists (§ 4). For a brand-new
parent, the same two lines before `save(parent, tx)` work identically.

This contract is why the first solar-system round's lazy getters answered 0 moons: the
moons had been created standalone (§ 11 has the second reason). The corrected
`SolarSystem.addMoon` is the reference implementation.

## 7. The cross-transaction link — the verified contract

A relation may also be assembled across transactions, not just created in one. Pinned by
`SolarCrossTxLinkTest` (examples/solar-system, commit `04414ce`), all four phases green:

| Tx | Action | Verified |
|---|---|---|
| A | the child saved **standalone** — no back-reference, no collection | the id assigned ✓ |
| B | the parent saved **standalone** — empty collection, no parent of its own | the id assigned ✓ |
| C | both loaded **fresh in one new transaction**; the child joins the collection; `update(parent)`; commit | the link commits atomically; the cascade upserted the EXISTING child with no «is exists» refusal ✓ |
| D | the parent loaded in yet another transaction; the lazy getter fires | the child served with all the fields ✓ |

Two subtleties verified by the same test:

- **Standalone saves without back-references are legal.** The child before the parent, the
  parent without its own parent — both persist loudly and cleanly. A child may be saved
  before the object it will later belong to.
- **The cascade does NOT backfill the child's back-reference.** After phase C the served
  child's `getParent()` was `null` — the link lives only in the parent's stored collection,
  the child's record serialized as-is. If the application navigates child → parent, set
  the back-reference yourself in phase C (`child.setParent(parent)` before the update).
  Whether the engine should auto-fill it is an open 2.3.0 question (task 2.3.0/10).

## 8. Reading patterns

**Every load runs inside a transaction** — the engine refuses tx-free loads
(«method must be executed in transaction»). The verified service-layer pattern, one
operation = one transaction:

```java
final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
try {
    final Collection<Planet> found = storage.load(Planet.class, "by_planet_name",
            new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.EQUALS, name), null), tx);
    // copy what you need out of the transaction's objects, then
    storage.commitTransaction(tx);
} catch (final RuntimeException e) {
    tx.rollback();
    throw e;
}
```

For read-only operations, `rollback()` in a `finally` is equally correct and cheaper than
a commit.

**The references come back as shells — the id is set, the fields are at their defaults.**
A `@XdStorageParentObject` back-reference on a loaded child (and the stored child references
in a collection, short of the lazy getter) carries only the id: `moon.getPlanet().getName()`
returns `null` until you hydrate (verified: the shell answers `name=null radius=0.0`).
There are three routes to the full record, all inside a transaction:

1. **Through the reference itself** — `storage.load(reference, tx)` hydrates THE SAME
   instance in place from the reference's id. No class+id pair, no new instance — the
   navigation chain reads naturally, and the fields plus the collection arrive on the
   object you hold (pinned by `MoonPlanetReferenceLoadTest`: the same-instance fill
   asserted, `name=null → "Neptune"` across the call):

   ```java
   final Planet planet = moon.getPlanet();   // the shell: id only
   storage.load(planet, tx);                 // the same instance, now fully hydrated
   ```

2. **By id** — `storage.load(Moon.class, reference.getId(), tx)` returns a NEW snapshot
   instance (the task-manager pattern):

   ```java
   for (final Moon reference : planet.getMoons()) {
       final Moon moon = storage.load(Moon.class, reference.getId(), tx);
       ...
   }
   ```

3. **The lazy getter** — `@XdStorageLoadByGetMethod` on the field makes the wrapper do it
   on the first access (§ above).

The whole collection hydrates in one call: `storage.load(references, tx)` runs the
per-reference fill on every element. The failure semantics differ by shape: a **dangling**
reference (no record under its id) throws `XdStorageException` in both forms; a reference
**invisible in the reader's MVCC snapshot** throws the softer
`XdStorageReferenceInvisibleException` in the single form but is **skipped quietly** in the
collection form (the element stays unfilled — count the hydrated fields if that matters);
an empty collection is a no-op.

The choice: hold a reference → load through it (child → parent back-references, the
navigation chains); have only the id → load by id; want the model to own the concern →
the lazy annotation.

**The lazy getters** (`@XdStorageLoadByGetMethod`) fire on the first call through the
generated wrapper, inside the calling thread's bound transaction:

- the first access must happen in-transaction; a failure marks the transaction
  rollback-only and throws `XdStorageRuntimeException` whose captured cause
  (`getRollbackOnlyCause()`) names the field;
- the loaded result is cached on the wrapper instance — the instance lives and dies with
  its transaction; do not carry loaded entities across transactions and expect the lazy
  fields to be there;
- the back-reference getter (`Planet.getStar()`) is lazy the same way and returns the
  parent record.

**The full-scan reads** need the always-true predicate — the engine refuses a `null`
predicate («predicate cannot be null»):

```java
storage.load(Planet.class, item -> true);
```

## 9. Search integration

- **Repeatable indexes.** `@XdStorageObjectSearchIndex` may be declared several times
  per class (IDXREPT 2.3.0/23) — an independent primary per query shape. Per index:
  the FIRST field of `indexFieldNames` is the primary (the B+tree seek), the remaining
  fields are filterable after the lookup. Cross-class needs ride `childrenIndexes`.
- The lookups no index serves stay client-side: load by an indexed field,
  filter in the application (`examples/solar-system`'s `planets --type` does exactly this).
- **The undeclared index name can answer silently empty** on some read paths — no error,
  no warning (task 2.3.0/10 F-B). Until the engine refuses uniformly, validate index names
  in the service layer: an index name is a stringly-typed contract with the annotation,
  and a typo costs you a silent-empty instead of an exception.
- **Enum fields** (SEARCH-GUIDE § 6 — read before indexing one):
  - `EQUALS` answers BOTH forms — the constant and its name string;
  - the stored keys live in **name-string alphabetical order**, never the declaration
    order — never rely on the enum's ordinal in any index behavior;
  - range operators on an enum are **refused loudly in both forms** (2.2.0/73); the
    explicit-order range API is the 2.3.0 design (2.3.0/01);
  - if the enum values change on an existing folder, the 2.2.1+ engine detects the old
    misordered layout and heals it at the first find (TME10-12); older versions need the
    re-population (TME9's remedy).
## 9.1 Full-text search (47 FTS, 2.3.0)

- **The annotation pair**: `@XdStorageFullTextSearchField` on a `String` field or a
  `String`-element collection (`List<String>`/`Set<String>` — the tags field is the
  prime case). Anything else annotated **refuses the class registration loudly** —
  the silent exclusion would be the believed-indexed field serving no searches.
- **The index = THE ROOT CATALOGUE (пословесный, v2.1)**: one document — the stem →
  the same-root word forms + the postings (the maintainer's directive «корень →
  однокоренные слова; каталог строится по корням слов»). Every save/update embeds
  the field's terms automatically (RU/EN tokenization → lowercase → stemming → the
  stop-core drop); nothing to build, nothing to schedule.
- **The recall is root-based, not fuzzy**: «восстановления» finds «восстановление»
  (the same root); a typo does NOT match (the Damerau tiers = the phase 2). The
  tokens split on ANY punctuation run — the paths/refs/versions search by parts
  («id=1613» → id + 1613).
- **The ranking**: OR by default — the documents matching MORE distinct query words
  rank first; `find(..., requireAllTerms=true)` = the strict AND filter.
- **The index-name scope (2026-12-18)**: the annotation's `index` attribute names an
  FTS index (`@XdStorageFullTextSearchField(index = "task-index")`); `find(cl,
  indexName, ...)` keeps a hit only when the document matches in a field BELONGING
  to that index; `null`/blank = all the indexes (the legacy behavior); an unknown
  name answers empty. Query-time filter over the resolved documents — no
  catalogue-format change, no rebuild.
- **The indexed-prefix limit (74 FTSCALE, 2.3.0)**: `maxChars = N` on the
  annotation indexes only the field's FIRST N characters (cut back to the last
  whitespace; the default 0 = the whole text). WHY: the catalogue write cost
  scales with the indexed text — a note-shaped body of hundreds of thousands of
  chars taxes every write; the prefix keeps the head-of-note vocabulary at a
  fraction of the cost (the real user's measured trade: the ~15% prefix ≈ the
  same first-place search quality). THE HONESTY: `fullTextStatus` names the
  truncated fields with their limits; a hit whose document text exceeded the
  prefix carries `indexedPartial = true` — the mid-body matches may be missing,
  load the document for the full text.
- **The write cost and the batches (74 FTSCALE)**: the catalogue persists through
  the caller's transaction — N saves in ONE transaction write it ONCE at the
  commit; N transactions write it N times. The bulk import batches its saves
  (`import-data --batch=N`, the sidecar batch write); a per-record-transaction
  importer pays the full catalogue per record.
- **The hit = THE KNOWLEDGE CARD (v3)**: `objectId`, `title` (the slug), `wordCounts`
  (the matched word forms with the per-document counts), `tags`, `sentences` (the
  matched-form quotes, the cap 5). **The body never rides the answer** — the card =
  the compact material for the context-limited models; the deep read = the explicit
  load by the id. The MVCC-consistent resolution — the deleted documents drop out of
  the answers naturally.
- **The lifecycle**: the delete needs no hook (the postings resolve the documents by
  the id); the re-save of the same id = the engine's first-committer-wins refusal —
  the change flow = `update()`; the reopen restores the trie (rebuild-at-open, the
  deterministic catalogue id) — `fullTextStatus(cl)` answers BUILT/MISSING + the
  document count without creating anything.
- **The agent surface**: the MCP `storage_fulltext_search`/`storage_fts_status`, the
  sidecar `/fts`+`/fts-status`, the shell `ft`+`fts-status`; MODEL.yaml carries the
  `fulltext: fields:` row per class.

- The comparison ladder for the index values: the same runtime type → the natural order;
  the numeric pair → numeric; otherwise the `String.valueOf` fallback. Ranges over
  `Instant`/`Duration` follow time/length, not the text form.

## 10. The exception surface

The surface is pinned (EXSURF, task 78) and deliberate — build the service layer on it:

- the CRUD operations (`save`, `load`, `update`, `delete`, the search) throw the **checked**
  `XdStorageException` and its subclasses (`XdStorageIOException`,
  `XdStorageWrapperGenerationException`,
  `XdStorageTrustBoundaryException`, `XdStorageReferenceInvisibleException`);
- `commitTransaction`/`rollback` throw the **unchecked** `XdStorageRuntimeException`
  (a commit failure cannot be meaningfully caught-and-continued — the catch→rollback
  pattern is sealed by the `XdStorageExceptionSurface` proxy);
- the collections coming back are **never null** — an empty result is an empty collection;
- the refusals are loud and name the problem: the tx-free load, the null predicate, the
  missing `@XdStorageObjectId`, the save of an existing record, the FK vetoes at commit.
  The two documented quiet spots: the getter-without-setter field drop (a WARN only, § 2)
  and the undeclared index name (§ 9).

## 11. The build and the wrappers — the stale-wrapper trap

**Any annotation change requires a clean rebuild.** The generated wrapper classes are
produced at build time (the `xdstorage-codegen-maven-plugin`, the same version as the
engine; applications that do not ship wrappers get the runtime compiler instead) and an
incremental build does not regenerate a wrapper whose source class only changed
annotations — the old wrapper (without the lazy, without the new index) silently keeps
serving. This cost the solar round a false «the annotation is vestigial» verdict: the
lazy getter "never fired" because the pre-annotation wrapper classes were still on the
classpath. `clean` + the wrapper regeneration is the model-change ritual:

```
mvn clean package          # or clean + the wrapper generation step you use
```

Symptoms that should immediately suggest stale wrappers: a newly annotated lazy getter
that returns the collection unchanged; a new index that "does not exist"; behavior that
contradicts this guide while the code looks right.

The runtime-codegen fallback (when the application does not ship wrappers) compiles at
first open — slower first use, same semantics.

**Logging:** ship a `logback.xml` in the first commit of any new application. Without one,
the codegen's fingerprint machinery floods the console with benign DEBUG
`NoSuchFieldException` walks (it probes the class's fields; the exceptions are its control
flow). The examples' WARN-level config is the template.

## 12. The on-disk reality

- Records are packed into **class fragments**: `data/<Class>/<Class>-<fragment>.yaml`,
  `fragmentSize` records per file (the `newOrGetFileStorage` parameter; 128 default,
  the solar example uses 200). One record = one YAML mapping inside the fragment's
  `objects:` list — **not** one file per record. Read fragments with a structure-only YAML
  reader; the typed reader instantiates the classes the files name (the trust boundary is
  load-bearing — DATACLI, task 83). Why 128 stays the default at the sweet-spot scale:
  [DECISION-GUIDE § The sweet spot, the defaults audit](DECISION-GUIDE.md#the-sweet-spot-honestniche-23017).
- The writes land in the **canonical form**: 2-space indent, LF, keys in the engine's
  stable order (CANYAML, task 53) — `python-yaml`/`yq` read every 2.2.0+ folder directly.
  Tab-indented legacy files are read tolerantly and re-canonicalized on the first rewrite.
- `MODEL.yaml` in the folder root describes the live class set (the skeleton at create,
  the refresh at every open) — machine-readable inventory for agents and tools.
- The journal (`journalWrites(true)`) sits in `journal/`; `verify()` and the backup tools
  are the operability layer (GUIDE § Operability).

## 13. Model evolution

- Adding/removing fields and classes: `executeStructureUpdate` plus the
  `schema-diff`/`migrate` tools (GUIDE § Structure updates). The missing fields read as
  their default values; nothing is destructive by default.
- Changing a field's simple type (e.g., a `String` status becomes an enum): the index
  trees of that field keep the old layout. 2.2.1+ detects the stale shape at the first
  find and rebuilds in place; on older versions re-populate the folder or drop the two
  tree files with the storage closed (GUIDE § the 2.2.0-era note).
- The enum **constant renames** break the stored name-strings (the record reads the
  constant as unresolvable) — treat enum constants as immutable names, add new ones
  instead of renaming.
- An annotation-only change (adding `@XdStorageLoadByGetMethod`, re-declaring an index)
  changes no stored data but changes the wrappers — § 11's clean rebuild applies.

## 14. The service layer around the model — the verified patterns

The examples converged on the same service shape; it is what makes the contracts above
hard to violate:

- **one operation = one transaction**, the timeout explicit
  (`beginTransaction(60_000L)`); commit on success, rollback on any `RuntimeException`;
- **decide every refusal before the first write** — the lookups that may reject (the
  missing parent, the duplicate name) happen first; the rejection rolls back and throws
  before anything is written;
- **navigation = the stored references + the explicit id loads** in the same transaction
  (§ 8) — no cross-transaction entity carrying;
- **a tiny query-constructor helper** per service (one place builds the
  `XdStorageSearchQuery`) keeps the operator/index-name pairing in one auditable spot;
- the reads that serve the UI copy the fields out and roll back — the transaction's
  objects are not kept beyond the transaction.

The reference implementations: `examples/task-manager` (the mature one) and
`examples/solar-system` (the lean one, ~250 lines of service+CLI).

## 15. The trap ledger

| # | Trap | Symptom | Cure |
|---|---|---|---|
| 1 | the collection-population contract (§ 6) | the parent's reads miss the children; the lazy = 0 | add to the collection + `update(parent)` in one tx |
| 2 | the stale wrappers (§ 11) | the new annotation does nothing | `clean` + regenerate; suspect it on any contradiction |
| 3 | the getter without a setter (§ 2) | the field never round-trips, WARN only | audit the accessors per model |
| 4 | the save of an existing record (§ 4) | «is exists» at commit | route graphs through `update` + the cascade |
| 5 | the undeclared index name (§ 9) | the query answers empty, exit 0 | validate the names in the service layer |
| 6 | the enum ordinal assumptions (§ 9) | the ranges refused; the order "wrong" | the name-string order; EQUALS takes both forms |
| 7 | the tx-free load (§ 8) | «must be executed in transaction» | wrap the reads; `rollback` in `finally` for read-only |
| 8 | the null predicate (§ 8) | «predicate cannot be null» | `item -> true` for the scans |
| 9 | no logback.xml (§ 11) | the DEBUG flood at startup | the logging config in the first commit |
| 10 | the back-reference not auto-set (§ 7) | `child.getParent()` = null after the link | set it yourself before the parent's update |
| 11 | the one-index-per-class limit (§ 9) | the second `@XdStorageObjectSearchIndex` does not compile | one index, the dominant field first, the client-side filters |
| 12 | `java.time` beyond the four types (§ 2) | the field silently does not round-trip | `String`/`Instant` instead |
| 13 | the reference shells (§ 8) | `child.getParent().getName()` = null, `0.0` — silently | hydrate first: `storage.load(ref, tx)` |

## 16. The model author's checklist

Before the first save of a new model:

- [ ] top-level class, a no-arg constructor, a getter+setter for every field including the id;
- [ ] `@XdStorageObjectPolicy(StoreAsClassObjects)` (or `StoreAsSingleObject`) — not the embedded default;
- [ ] `@XdStorageObjectId` on a `Long` (or `Integer`/`String`) id;
- [ ] exactly one `@XdStorageObjectSearchIndex`, the dominant equality field FIRST in `indexFieldNames`;
- [ ] the relations: `@XdStorageAutoSave` on the parent's side AND `@XdStorageParentObject` on the child's — both, or the relation does not exist;
- [ ] enum fields: `EQUALS`-only usage planned, no ranges, the constants treated as immutable names;
- [ ] `java.time` fields limited to `Instant`/`LocalDate`/`LocalDateTime`/`Duration`;
- [ ] a `logback.xml` in the application;
- [ ] `clean` in the build after the last annotation touch;
- [ ] the write paths: the children join the collections before the parent's save/update — one transaction per operation.

## 17. The blobs — the binary payloads (2.3.0)

A `byte[]` field annotated `@XdStorageBlob` leaves the record file: the bytes
live in a content-addressed side file, the record YAML carries the bare
SHA-256 hash — a 64-character ref, not the byte wall.

```java
@XdStorageObjectPolicy(StoreAsClassObjects)
public class Note {
    @XdStorageObjectId private Long id;
    private String title;
    @XdStorageBlob(mimeType = "image/png", lazy = false)
    private byte[] screenshot;
    // getters + setters as usual
}
```

The on-disk shape:

```
<folder>/
  data/Note/...            # the record YAML: value: '<sha256>', type: '[B'
  blobs/
    63/896720...9b         # the content: blobs/<hash[:2]>/<hash[2:]>
```

- **The dedup is free**: the same screenshot in ten records = ONE file (the
  content addressing).
- **The 10 MB cap** per blob on save — the bigger files are the file system's
  territory, not the storage's.
- **The load modes**: `lazy = false` (the default) materializes the bytes
  during the record load (byte-exact, pinned). `lazy = true` leaves the field
  `null` and remembers the hash — the explicit
  `XdStorageProvider.materializeBlobs(instance)` fills the bytes (the count of
  the fields filled; repeatable — any loaded copy of the same record fills
  itself). THE UPDATE CONTRACT: an `update()` of an instance with a
  not-yet-materialised lazy field DROPS that field's reference (the null
  replaces the hash) — materialise or re-set the field before the update.
- **The integrity**: `XdStorageProvider.verify(folder)` audits the layer —
  the corrupt content (the hash mismatch), the missing file (a record points
  to nothing) = the CORRUPT findings; the unreferenced file = the ORPHAN
  warning.
- **The sweep**: `XdStorageProvider.sweepBlobs(folder)` deletes the orphans
  (run after the deletes are committed and checkpointed).
- **The blob-less read contexts** (the raw probes, the storage-neutral data
  tools) answer `null` for the blob field + a WARN — they see the hash, not
  the bytes.
- **The journal replay re-writes the blob** on re-save (the dedup no-op) —
  a replay self-heals a missing side file from the record's bytes.

## 17.5 The vectors — semantic search (2.3.0)

A `byte[]` field annotated `@XdStorageVector(dimensions = N)` holds the
application model's embedding (float32 little-endian, N × 4 bytes). THE
CONTRACT: the engine NEVER computes the embeddings — the vector comes from
your model; the engine stores it (through the blob store — the record YAML
carries the hash), indexes it and answers the exact cosine kNN:

```java
@XdStorageVector(dimensions = 1536)
private byte[] embedding;   // your model's output, dim × 4 bytes

// the search:
List<XdStorageVectorHit> hits = storage.findNearest(Note.class, queryVector, 5);
```

- the hits rank by the similarity desc (1.0 = the identical direction);
- THE DIMENSION GUARD: a query of any other length refuses by name;
- the measured scale: the exact scan = ~9 ms per query at 1k vectors, ~64 ms
  at 10k (256 dims; the 1536-dim models ≈ 6× more) — the approximate-index
  round (HNSW) is the future increment, not promised;
- the index = the per-class machine object (`vector-index-<Class>`); the
  writes maintain it automatically; the save without the vector answers
  nothing in the semantic search (the absent speaks for itself).

## 18. Your own model in 30 minutes — the end-to-end walkthrough

The complete cycle for a fresh project: the annotations → the build (the wrappers
shipped) → the create/search/full-text → the reopen. Everything below compiles
against `xdstorage` 2.3.0 on a JDK 8+ build (the RUNTIME = a bare JRE).

### Step 1 — the two entity classes (the whole model)

```java
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectIdIndexType(indexType = XdStorageIndexType.BTree)
@XdStorageObjectSearchIndex(indexName = "by_title", indexFieldNames = {"title"}, unique = true)
public class Book {
    @XdStorageObjectId
    @XdStorageObjectFieldProperties(idGeneratorType = XdStorageIdGeneratorType.DATABASE_GENERATOR)
    private Long id;
    private String title;
    @XdStorageFullTextSearchField
    private String summary;
    @XdStorageAutoSave
    private List<Review> reviews = new ArrayList<>();
    // getters/setters обязательны (the engine binds through them)
}

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreWithParentObject)
public class Review {
    @XdStorageObjectId
    private Long id;
    private int stars;
    private String text;
    // getters/setters
}
```
The rules that bite (§ 15): the getters/setters REQUIRED (the id without the pair =
«must have identifier field»); the FTS fields = the String or the String-collection
ONLY (anything else refuses the registration loudly); the child collection without
`@XdStorageAutoSave` = the stale-view trap.

### Step 2 — the build ships the wrappers (the bare-JRE guarantee)

```bash
mvn install -DskipTests && mvn -f tools/xdstorage-tools clean package -DskipTests
# YOUR application: either the xdstorage-codegen maven plugin or, for a plain build:
java -cp "target/classes:$(cat cp.txt)" io.github.xdstorage.tools.GenerateWrappers target/classes
```

### Step 3 — create, search, full-text, reopen

```java
IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
        "books", "/var/lib/books", 128, FilesFormat.YAML);
IXdStorageTransaction tx = storage.beginTransaction();

Book b = new Book();
b.setTitle("XdStorage in Action");
b.setSummary("the embedded store with full text search and walls");
b.getReviews().add(review(5, "the YAML readability is the killer feature"));
storage.save(b, tx);                    // the cascade upserts the review in the same tx
storage.commitTransaction(tx);

// the indexed seek
Book found = storage.load(Book.class, "by_title",
        new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
            IXdStorageCriterionOperator.EQUALS, "XdStorage in Action"), null), tx)
        .iterator().next();

// the full text (the RU/EN stemming: «поиск» finds «поиска»)
Collection<XdStorageStringTermsHit> hits =
        storage.find(Book.class, null, "поиска", 10, false, tx);
// the hits = the cards: the id, the words with the counts, the sentences

// the reopen = the full state (the journals folded at the clean shutdown)
storage.shutdown();
```

### Step 4 — the multi-agent surface (no code)

The SAME base over the tools jar: `sidecar` (the HTTP), `mcp` (the agent tools),
`shell` (the interactive) — DEPLOYMENT.md § 3. The KB model in this repo
(io.github.xdstorage.model) = the live example of everything above at the 13-class
scale (the labels, the statuses, the edges, the skills with the receipt cascade).


## References

- [GUIDE.md](GUIDE.md) § Defining the data model — the annotation mechanics, the field-type tables;
- [SEARCH-GUIDE.md](SEARCH-GUIDE.md) — the query API, the comparison ladder, the enum semantics § 6;
- [EMBEDDING.md](EMBEDDING.md) § Codegen requirements — the wrapper generation;
- the pins: `XdStorageAutoSaveCascadeTest` (the upsert contract),
  `SolarCrossTxLinkTest` (the cross-transaction link, § 7), the task-manager suite;
- tasks: [2.3.0/10](tasks/2.3.0/10-loadbyget-vestigial.md) (the corrected LoadByGetMethod
  findings, F-A..F-D), 2.2.0/73 (the enum ranges), 2.3.0/01 (the enum range API design),
  83 (DATACLI/MODEL.yaml), TME9 + TME10-12 (the enum index order and the healing).
