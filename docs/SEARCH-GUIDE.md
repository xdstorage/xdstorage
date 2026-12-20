# XdStorage — the search engine guide

## Contents

- [1. The mental model](#1-the-mental-model)
- [2. The plumbing every example uses](#2-the-plumbing-every-example-uses)
- [3. The query reference](#3-the-query-reference)
- [4. The type × criteria matrix — what each answer means](#4-the-type--criteria-matrix--what-each-answer-means)
- [5. Searching through children](#5-searching-through-children)
- [6. The enum semantics — read this before indexing an enum](#6-the-enum-semantics--read-this-before-indexing-an-enum)
- [7. Null values](#7-null-values)
- [8. The MVCC posture — what a concurrent find may include](#8-the-mvcc-posture--what-a-concurrent-find-may-include)
- [9. The lifecycle recipes](#9-the-lifecycle-recipes)
- [10. The worked example — the task manager, end to end](#10-the-worked-example--the-task-manager-end-to-end)
- [11. The sources — every claim's pin](#11-the-sources--every-claims-pin)


How to **search** an XdStorage folder: declare an index, query it correctly, and know
exactly what every answer means. The semantics documented here are **pinned** — every
claim cites the test that pins it, and every code example in this guide runs in the
test suite (`io.github.xdstorage.docs.SearchGuideExamplesTest`): a guide whose examples
run cannot rot silently. The companion documents: [EMBEDDING.md](EMBEDDING.md) (adopt
and operate the storage), [AGENTS-GUIDE.md](AGENTS-GUIDE.md) (the agent-facing tool
recipes), [GUIDE.md](GUIDE.md) (the full reference manual), [BENCHMARKS.md](BENCHMARKS.md)
(the measured numbers). This guide teaches the search engine; nothing else.

The worked domain throughout: a tiny **task manager** (an enum status — the shape real
users stumble on) plus a **mixed-content document** field (numeric-looking strings and
words in one index — the other classic trap). Both come straight from the field feedback
that produced tasks [70](tasks/2.2.0/70-searchfixes.md) and [71](tasks/2.2.0/71-search-coverage.md).

All the thrown types are guaranteed by the exception-surface contract (the checked
`XdStorageException` bucket for every operation — see EMBEDDING § The exception-surface
contract, EXSURF 78); the guide describes semantics, the surface guarantees the types.

## 1. The mental model

**An index is one annotation on the entity class.** You never open, fill, or manage the
index yourself — the engine maintains it in the SAME transaction as the data write:

```java
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "by_status", indexFieldNames = {"status"}, t = 16)
public static class Task {
    @XdStorageObjectId
    private Long id;
    private String title;
    private TaskStatus status;

    public Long getId() { return id; }
    public void setId(final Long id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(final String title) { this.title = title; }
    public TaskStatus getStatus() { return status; }
    public void setStatus(final TaskStatus status) { this.status = status; }
}
```

- The **first** field of `indexFieldNames` is the *primary index value* — the queries
  below run against it. The remaining entries become filterable secondary values (§3.5).
- `indexName` is what you pass to every query — an unknown name throws `XdStorageException`.
- The annotation is **repeatable**: one class may declare several search indexes —
  an independent primary key per query shape (e.g. by `name` and by `tag`); each
  declaration names its own `indexName`, and every index gets its own B+tree pair.
- `unique = true` (APPASKS A-4) makes the index's **first field** a unique key on
  the write side: the save of a duplicate refuses with the named exception —
  «the unique index 'by_name' already holds 'alpha' (record 4)» — the same-record
  update is exempt (the own id), the delete frees the key, and the `null` keys are
  not indexed (the multiples allowed). The flag lands in `MODEL.yaml`
  (`unique: true` in the index's row) — the agents read it without the classpath.

- `t` is the B+tree minimum degree (default 64; the configuration-study optimum —
  [PERFORMANCE-RECOMMENDATIONS.md](history/PERFORMANCE-RECOMMENDATIONS.md)). Leave it alone
  unless you have measured a reason.

**Physically, one index = a pair of B+trees**, materialized as two files per index under
`indexes/XdStorageBTree/`: the **search tree** (`<Class>-<index>.yaml`, keyed by the
indexed value, then the object id) and the **key tree** (`<Class>-key_<index>.yaml`,
keyed by the id). The engine reads and writes them itself; the names matter to you only
for the recovery recipes (§9.7). The trees are **derivable structures**: they are built
from the data fragments, so a lost or torn tree is never data loss — the engine rebuilds
it (§9.7).

**When is it created?** With the class's first record — and an index over a class with
no records yet answers queries with the empty result, not an error (§9.1). The records
saved before the index existed are covered too: the structure-update machinery rebuilds
a changed index (§9.2).

**Which storage policies can be searched?** The independently stored ones —
`StoreAsClassObjects` (fragmented class files) and `StoreAsSingleObject` (one file per
object). Both are pinned end-to-end: the save → find → reopen → update/delete contract
holds on each (`XdStorageSearchPolicyLifecycleTest.classObjects_UpdateWithoutGhosts`,
`.singleObject_DurableFind_UpdateDelete` — task 71). An embedded `StoreWithParentObject`
class has no independent index; it is found through its parent, not searched.

## 2. The plumbing every example uses

The examples below share three helpers, quoted from the runner verbatim — every search
runs inside a transaction, and `count` / `find` answer through the same query object:

```java
/** Every example runs inside a transaction — the count helper of the examples. */
private long count(final IXdFileStorage storage, final Class<?> cl, final String index,
                   final IXdStoragePrimaryCriterion criterion) throws Exception {
    final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
    try {
        return storage.count(cl, index, new XdStorageSearchQuery(criterion, null), tx);
    } finally {
        tx.rollback();
    }
}

/** Every example runs inside a transaction — the find helper of the examples. */
private <T> List<T> find(final IXdFileStorage storage, final Class<T> cl, final String index,
                         final IXdStoragePrimaryCriterion criterion) throws Exception {
    final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
    try {
        return new ArrayList<>(storage.load(cl, index,
                new XdStorageSearchQuery(criterion, null), tx));
    } finally {
        tx.rollback();
    }
}
```

The second reference domain: a document with a **mixed-content** code field and a
numeric secondary — the shape that breaks naive expectations (§4):

```java
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "code_idx", indexFieldNames = {"code", "amount"}, t = 16)
public static class Doc {
    @XdStorageObjectId
    private Long id;
    private String code;
    private Long amount;

    public Long getId() { return id; }
    public void setId(final Long id) { this.id = id; }
    public String getCode() { return code; }
    public void setCode(final String code) { this.code = code; }
    public Long getAmount() { return amount; }
    public void setAmount(final Long amount) { this.amount = amount; }
}
```

Its seed (ids in this order): `100·10, alpha·20, 200·30, Alpha·40, 300·40, alpha·50,
400·60, beta·70` — deliberately mixing numeric-looking strings, words, and case variants.

## 3. The query reference

### 3.1 EQUALS — the exact match, case-sensitive

```java
assertEquals(2, count(storage, Doc.class, "code_idx",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "alpha")));
assertEquals(1, count(storage, Doc.class, "code_idx",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "Alpha")));
assertEquals(1, count(storage, Doc.class, "code_idx",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "100")));
assertEquals(0, count(storage, Doc.class, "code_idx",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "ALPHA")));
```

The match is exact and case-sensitive — `"alpha"` and `"Alpha"` are different keys.
`count` and `find` always agree (`count == find.size() == a brute-force in-memory
filter` on every value — `XdStorageSearchCoverageMatrixTest.equalsCells_TheParity`,
`XdStorageSearchPropertyTest` for the randomized version; the mixed-content tree holds
the parity too — `XdStorageMixedParityReproTest.mixedParity_CountEqualsFindEqualsBruteForce`).

### 3.2 RANGE — GT / GTE / LT / LTE / BETWEEN

The bound semantics, on a tree whose values are numeric-looking strings of one width
(`100, 200, 300, 400, 500`):

```java
assertEquals(3, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
        IXdStorageCriterionOperator.BETWEEN, new XdStorageRange("200", "400"))),
        "BETWEEN includes both bounds");
assertEquals(3, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
        IXdStorageCriterionOperator.GT, "200")), "GT excludes the lower bound");
assertEquals(4, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
        IXdStorageCriterionOperator.GTE, "200")), "GTE includes the lower bound");
assertEquals(2, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
        IXdStorageCriterionOperator.LT, "300")), "LT excludes the upper bound");
assertEquals(3, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
        IXdStorageCriterionOperator.LTE, "300")), "LTE includes the upper bound");
```

`BETWEEN` takes an inclusive `XdStorageRange(from, to)`; `from > to` matches nothing;
`IN`'s bounds semantics and the null-bound loudness: see
`XdStorageRangeSearchQueryTest.betweenSemantics` and `.nullsNeverSatisfyRangeOperators`
(nulls never satisfy any range operator — `IS_NULL`/`IS_NOT_NULL` remain the null tests).
A lower-bound-only `GT`/`GTE` walks everything after the bound; the measured costs live
in [BENCHMARKS.md](BENCHMARKS.md), the plan/fallback matrix (including the "range on a
class whose id index is Hash degrades to a scan" rule) in [GUIDE.md](GUIDE.md) § Search
engine and in `explain()` (`XdStorageQueryPlanTest`).

**Watch the field's storage type, not the values' look** — §4 is entirely about this.

### 3.3 IN — the union of the per-value EQUALS

```java
assertEquals(3, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
        IXdStorageCriterionOperator.IN, Arrays.asList("alpha", "beta"))));
assertEquals(2, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
        IXdStorageCriterionOperator.EQUALS, "alpha")));
assertEquals(1, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
        IXdStorageCriterionOperator.EQUALS, "beta")));
```

Duplicates in the list deduplicate; an empty list matches nothing; the array form works
(`XdStorageRangeSearchQueryTest.inSemantics`). The union law:
`XdStorageSearchCoverageMatrixTest.inCell_MatchesThePerValueEquals`.

### 3.4 ORDER BY, offset, limit — the page

```java
final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
final XdStorageSearchQuery page2 = new XdStorageSearchQuery(
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.GTE, "100"), null)
        .orderByPrimary(false)   // false = ascending
        .limit(2)
        .offset(1);
final List<Doc> docs = new ArrayList<>(storage.load(Doc.class, "code_idx", page2, tx));
tx.rollback();
assertEquals(2, docs.size());
assertEquals("200", docs.get(0).getCode(), "the offset skipped the first in order");
assertEquals("300", docs.get(1).getCode());

final IXdStorageTransaction tx0 = storage.beginTransaction(60_000L);
final XdStorageSearchQuery emptyPage = new XdStorageSearchQuery(
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.GTE, "100"), null)
        .orderByPrimary(false)
        .limit(0);
assertEquals(0, storage.load(Doc.class, "code_idx", emptyPage, tx0).size(),
        "LIMIT 0 = the legal empty page");
tx0.rollback();
```

The ordering is by the primary index value — ascending with `orderByPrimary(false)`,
descending with `true`. The pages are exact; an offset past the end yields an empty
page (`XdStorageQueryShapingTest.offsetAndLimitPages`, `.orderByAscendingOnBothIdIndexTypes`,
`.orderByDescendingOnBothIdIndexTypes`). On a single-criterion ascending range the
limit is **pushed down into the walk** — the walk stops when the page is full
(`.limitTerminatesTheOrderedWalk`); `DESC` pages do not get this win (the leaf chain is
singly linked). Without `ORDER BY`, the page order is deterministic within a snapshot,
not an API contract.

### 3.5 AND — the primary criterion + the secondary field criterion

```java
final XdStorageSearchQuery both = new XdStorageSearchQuery(
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "alpha"),
        new XdStorageCriterion("amount", IXdStorageCriterionOperator.EQUALS, 20L));
final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
final List<Doc> docs = new ArrayList<>(storage.load(Doc.class, "code_idx", both, tx));
tx.rollback();
assertEquals(1, docs.size());
assertEquals(20L, docs.get(0).getAmount());

// the composite form: AND/OR/NOT over field criteria
final XdStorageComplexCriterion midAmount =
        new XdStorageComplexCriterion(new XdStorageCriterion(
                "amount", IXdStorageCriterionOperator.GTE, 30L))
                .and(new XdStorageCriterion("amount", IXdStorageCriterionOperator.LTE, 50L));
final XdStorageSearchQuery composite = new XdStorageSearchQuery(
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.GTE, "100"), midAmount);
final IXdStorageTransaction tx2 = storage.beginTransaction(60_000L);
final List<Doc> mids = new ArrayList<>(storage.load(Doc.class, "code_idx", composite, tx2));
tx2.rollback();
assertEquals(4, mids.size(), "amounts 30, 40, 40, 50");
```

The secondary criterion evaluates on the already-fetched record — it is the AND over
the primary answer. The composite `XdStorageComplexCriterion` (`and`/`or`) and
`XdStorageCriterionNot` compose arbitrary shapes
(`XdStorageRangeSearchQueryTest.compositionWithChildAndCompositeCriteria`); the
child-criteria (`XdStorageChildCriterion`) and the OR-of-two-primaries query are in
[GUIDE.md](GUIDE.md) § Search engine.

### 3.6 count and explain

`storage.count(cl, indexName, query[, tx])` counts the matches without building the
result collection — the examples above use it interchangeably with `find`, and the
matrix holds them equal in every cell. The query plan — seek vs range walk vs scan,
the bound shape, the fallback reason — is a read-only call away:
`storage.explain(cl, indexName, query)` (`XdStorageQueryPlanTest`), and
[DECISION-GUIDE.md](DECISION-GUIDE.md) § Query plans narrates it.

## 4. The type × criteria matrix — what each answer means

The guide's centerpiece. The engine compares keys through a small ladder
(`XdStorageSearchIndexKey.compareValues`, mirrored from the node level by the task-70
fix — [70](tasks/2.2.0/70-searchfixes.md)):

1. **Same runtime type** → the type's natural order: strings compare
   **lexicographically** (so `"99"` sorts after `"100"` — digit-by-digit, not
   numerically), numbers numerically, enums never reach this path as stored keys
   (§6);
2. **Different types, both parse as numbers** → the numeric pair (a `Long` criterion
   of 300 matches a string-stored `"300"`);
3. **Otherwise** → the `String.valueOf` fallback (an enum's string form is its
   constant name; that is why the EQUALS enum criterion answers both forms, §6).

The matrix (every ✓ cell = the pinned parity with the brute-force filter;
`XdStorageSearchCoverageMatrixTest` is the exhaustive estate):

| Indexed field | EQUALS | IN | RANGE (GT/GTE/LT/LTE/BETWEEN) |
|---|---|---|---|
| **String** (any content) | exact, case-sensitive ✓ | the union of the per-value answers ✓ | the **lexicographic** walk — the content's string order, always |
| **Numeric** (`Long`/`Integer`/`int`) | numeric match ✓ | numeric ✓ | **numeric** bounds; the inclusive/exclusive per-operator contract (§3.2) ✓ |
| **String field, numeric-looking values** | the string form ✓; a numeric-typed bound **coerces** (the ladder's numeric pair) ✓ | the values' own form ✓ | the tree order is **still lexicographic** — the same-type rule outranks the look |
| **enum** | ✓ both forms (the constant and its name) | ✓ both forms (ENUMBOUNDS [73](tasks/2.2.0/73-search-enum-bounds.md): the elements compare through the same ladder — the constants and the name strings serve alike) | the **plain forms refuse loudly** (the order unnamed — the message names the API forms); the explicit-order API serves (ENUMRANGE [2.3.0/01](tasks/2.3.0/01-enum-range-api.md)): `XdStorageEnumRange.byName(from, to)` = the name-alphabetical bounded walk, `.byOrdinal(from, to)` = the declaration-ordinal fetch-filter (the scan-shaped plan) — §6 |
| **null-valued records** | the primary-field null keys sit IN the tree — the `EQUALS(null)` seek answers them (the found contract); the SECONDARY nulls are not carried (§7) | — | the explicit form = `XdStorageNullCriterion` (APPASKS A-5, [2.3.0/12](tasks/2.3.0/12-app-developer-asks.md)): **IS NULL = the `NULL_SCAN`** (the class scan — the index cannot see the null-keyed records), **IS NOT NULL over a declared field = the full index walk** — the `explain()` labels the plan; the child join: the absent copies ARE the null (§5) |
| **through a child** (`XdStorageChildCriterion`) | `EQUALS` (the deprecated `CONTAINS` alias) — the ladder compare, the SAME normalization as the primary path (§4): the enum ✓ both forms, the numeric ✓, the numeric-typed value coerces | ✓ (CHILDRANGE [2.3.0/02](tasks/2.3.0/02-child-range-in.md)): the ladder membership over the copies | ✓ (the same round): `GT`/`GTE`/`LT`/`LTE`/`BETWEEN` — the per-record filters over the flattened copies (§5: no child-side tree — the scan-shaped semantics; the null copies never pass; both BETWEEN ends inclusive; an enum pair orders by name) |

The null criterion in code (the runner blocks verbatim):

```java
            // [guide: null-criterion]
            // IS NULL = the scan: the records the index cannot see answer
            assertEquals(1, count(storage, Doc.class, "code_idx",
                    new io.github.xdstorage.search.query.XdStorageNullCriterion("code", false)),
                    "IS NULL reaches the null-valued records (the scan)");
            // IS NOT NULL = the full index walk over the declared field
            assertEquals(1, count(storage, Doc.class, "code_idx",
                    new io.github.xdstorage.search.query.XdStorageNullCriterion("code", true)),
                    "IS NOT NULL walks the index");
            // [guide: null-criterion]
```

(`SearchGuideExamplesTest.nullCriterionScanAndWalkServe`; the exhaustive cells:
`XdStorageNullCriterionTest` — the scan/walk/undeclared directions, the child
absence, the unknown-field refusal. The mixed query form (a null criterion beside
a primary or another criterion type) refuses loudly — the null scan is a dedicated
plan.)

The child-join row is an operator-family switch, not a field type: the criterion
reaches through the parent's child field into the child's own index declaration, and
the parent answers when ANY child matches. The full semantics — the flattened-copy
model, the id dance, the policies, the propagation caveat — in §5.

The mixed-content worked example — the seeded tree's string order is
`100 < 200 < 300 < 400 < Alpha < alpha < alpha < beta` (uppercase sorts before
lowercase), so a range bound on a mixed tree walks the *string* order, digits and
words alike:

```java
// the string order of the seeded tree:
//   100 < 200 < 300 < 400 < Alpha < alpha < alpha < beta
assertEquals(6, count(storage, Doc.class, "code_idx", new XdStoragePrimaryCriterion(
        IXdStorageCriterionOperator.GT, "200")),
        "GT 200 = the string-order successors of \"200\" — digits and words alike");
```

(`XdStorageSearchCoverageMatrixTest.mixedTreeRange_TheTreeOrderSemantics` — the
documented tree-order semantics; a strictly-numeric filter over such a tree = the
caller's in-memory post-filter.)

The cross-type cells, both directions:

```java
assertEquals(0, count(storage, Doc.class, "code_idx",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, 12345L)),
        "a numeric bound over word-shaped strings matches nothing — the empty");
assertEquals(1, find(storage, Doc.class, "code_idx",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "alpha-3")).size(),
        "the exact string match still serves after the numeric miss");
```

A foreign-typed bound that shares no numeric form answers the **empty** — never
an NPE, and the miss does not poison the subsequent seeks
(`XdStorageMixedTypeSeekPinTest`, both file formats, task [39](tasks/2.2.0/39-multi-index-point-search.md)).
The coercion direction:

```java
// the tree stores the codes as STRINGS; the criterion is a Long — both
// sides parse as numbers, so the ladder compares them numerically
assertEquals(1, count(storage, Doc.class, "code_idx",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, 300L)));
```

(The ladder's numeric pair — the task-70 fix in `XdStorageSearchIndexKey.compareValues`;
pinned by the runner, `SearchGuideExamplesTest.numericFormMatchesAcrossTypes`.)

## 5. Searching through children

The parent's index can **join with an index declared on a child class**: a criterion
reaches through the parent's child field, and a parent answers when at least one of
its children satisfies it. The declaration:

```java
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectSearchIndex(indexName = "proj_idx", indexFieldNames = {"name"}, t = 16,
        childrenIndexes = {@XdStorageObjectChildSearchIndex(childFieldName = "tasks",
                childClassIndexName = "task_idx")})
public class ChildJoinProject {
    @XdStorageObjectId
    private Long id;
    private String name;
    private List<ChildJoinTask> tasks = new ArrayList<>();
    // getters and setters, addTask …
}

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreWithParentObject)
@XdStorageObjectSearchIndex(indexName = "task_idx", indexFieldNames = {"title", "status", "points"}, t = 16)
public class ChildJoinTask {
    @XdStorageObjectId
    private Long id;
    private String title;
    private ChildJoinStatus status;   // an enum — see the matrix below: the child path normalizes (§5.2)
    private Long points;
    // getters and setters
}
```

(The declarations quote the suite's entity files
`io.github.xdstorage.docs.ChildJoinProject` / `.ChildJoinTask` modulo the field
abbreviations — the annotation lines are verbatim. The entities are TOP-LEVEL on
purpose: a nested parent with a collection-typed child field breaks the runtime
wrapper codegen — the `Outer$Inner` binary name leaks into the generated generic
signature.)

Both names are required and must exist: `childFieldName` is the parent's field holding
the children (a collection, an array, a Map, or a single reference); `childClassIndexName`
is the `indexName` of a `@XdStorageObjectSearchIndex` declared on the CHILD class. The
child's declaration doubles as **the schema of the join**: the child's declared
simple-typed fields are what the parent's index sees. The engine flattens those values
into the **parent's index record** at the parent's save — the child criterion evaluates
that copy, not the child's own tree at query time. (For an embedded child —
`StoreWithParentObject` — the own-index declaration produces no files of its own: it is
the copy schema, verified by the probe's folder walk.)

### 5.1 The query: ANY matched child answers the parent once

```java
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final XdStorageChildCriterion byTask = new XdStorageChildCriterion(
                    "tasks", ChildJoinTask.class, "title",
                    IXdStorageChildCriterionOperator.CONTAINS, "alpha");
            final List<ChildJoinProject> hits = new ArrayList<>(storage.load(
                    ChildJoinProject.class, "proj_idx", new XdStorageSearchQuery(null, byTask), tx));
            tx.rollback();
            assertEquals(1, hits.size(), "two children match — the parent answers once");
            assertEquals("alpha-project", hits.get(0).getName());
            
```

- **ANY semantics**: one matching child out of N is enough; two children matching the
  same value still answer the parent **once** (the child ids deduplicate in the
  parent's record).
- A parent with no children (or no matching children) never answers.
- The child criterion rides as the **AND post-filter**: pair it with a primary
  criterion to walk straight to the answer, or leave the primary `null` and scan the
  whole index through the children (the cost = the full index scan — `explain()` shows
  it).
- The exact answer is observable, pinned cell by cell:
  `XdStorageChildSearchJoinMatrixTest.joinAnyChildAnswersOnce`, `.joinNoMatchEmpty`.

### 5.2 The child path normalizes — the same ladder as the primary path

```java
            // the enum child field: BOTH forms match (the ladder — see §4)
            assertEquals(1, count(storage, ChildJoinProject.class, "proj_idx",
                    childTaskCriterion("status", ChildJoinStatus.OPEN)));
            assertEquals(1, count(storage, ChildJoinProject.class, "proj_idx",
                    childTaskCriterion("status", "OPEN")));
            // a numeric child field answers numerically; a numeric-typed value
            // coerces against a numeric-looking String copy
            assertEquals(1, count(storage, ChildJoinProject.class, "proj_idx",
                    childTaskCriterion("points", 10L)));
```

The operator is `IXdStorageChildCriterionOperator.EQUALS` — exact equality evaluated
per child through the engine's **normalization ladder** (the same one as §4: the
same-type natural compare, then the numeric-coercion pair, then the
`String.valueOf` fallback). The old `CONTAINS` name survives as a deprecated alias
(it always was exact equality, never substring containment):

- an **enum** child field answers BOTH forms (the constant and its name-string are
  the same key through the name fallback — the stored copy's YAML round-trip makes
  the string form the reopen shape);
- a **numeric** child field answers numerically, and a numeric-typed criterion
  value coerces against a numeric-looking String copy (`"250"` matches `250L`);
- an unknown `childFieldName`, an undeclared child class or an undeclared child
  criterion field refuses **loudly** at the query entries — the mirror of the
  unknown-index-name refusal (CHILDGAPS 76 closed the silent-empty family).

The operator family expanded beyond EQUALS (CHILDRANGE
[2.3.0/02](tasks/2.3.0/02-child-range-in.md)): `IN`, `GT`, `GTE`, `LT`, `LTE`,
`BETWEEN` serve through the join — **the per-record filters over the flattened
copies**. There is no child-side tree to walk, so the whole family is the
scan-shaped semantics (labeled by `explain()`: *«child filter over the
flattened copies — the scan, not a walk»*); the contracts mirror the primary range
family exactly: a **null copy never passes**, a null bound and a foreign-type pair
fail **loudly**, both `BETWEEN` ends are **inclusive**, `IN` demands a
Collection/array and rides the same ladder (an enum child field answers both
forms; an enum pair orders **by name** — the copies' stored shape; the
`byOrdinal` explicit-order API is the primary-path feature, §6):

```java
            // [guide: child-range]
            // IN over the copies: the ladder membership — any matched child answers
            assertEquals(1, count(storage, ChildJoinProject.class, "proj_idx",
                    new XdStorageChildCriterion("tasks", ChildJoinTask.class, "status",
                            IXdStorageChildCriterionOperator.IN,
                            Arrays.asList(ChildJoinStatus.OPEN, ChildJoinStatus.CLOSED))),
                    "the IN membership over the copies");
            // [guide: child-range]
            // [guide: child-range]
            // the range family over the copies: the per-record filter, both ends inclusive
            assertEquals(1, count(storage, ChildJoinProject.class, "proj_idx",
                    new XdStorageChildCriterion("tasks", ChildJoinTask.class, "points",
                            IXdStorageChildCriterionOperator.BETWEEN, new XdStorageRange(15L, 25L))),
                    "points BETWEEN [15..25] = the alpha-CLOSED child (20)");
            assertEquals(1, count(storage, ChildJoinProject.class, "proj_idx",
                    new XdStorageChildCriterion("tasks", ChildJoinTask.class, "points",
                            IXdStorageChildCriterionOperator.GT, 15L)),
                    "points > 15 = the 20 and the 30 copies");
            assertEquals(0, count(storage, ChildJoinProject.class, "proj_idx",
                    new XdStorageChildCriterion("tasks", ChildJoinTask.class, "points",
                            IXdStorageChildCriterionOperator.LT, 10L)),
                    "no copy below 10 — the childless project answers nothing");
            // [guide: child-range]
```

(`SearchGuideExamplesTest.childRangeThroughJoinServes`; the exhaustive cells:
`XdStorageChildRangeTest` — the IN/GT/GTE/LT/LTE/BETWEEN matrix, the null-copy
cells, the undeclared-field gate riding the new operators.)

### 5.3 The id dance — a child whose id is not assigned yet

An auto-generated child id lands at the commit — possibly AFTER the parent's index
record was assembled. The engine defers such a child's part of the record
(`XdStorageSearchIndexRecordConfermer`): an observer reports the id when it arrives,
and the record is stamped only when every deferred child is identified. The explicit,
the deferred and the mixed orders all serve — live and after a reopen:

```java
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final ChildJoinProject deferred = new ChildJoinProject();
            deferred.setName("dance-project");
            deferred.addTask(task(null, "dance-alpha", ChildJoinStatus.OPEN, 1L));
            deferred.addTask(task(500L, "dance-explicit", ChildJoinStatus.OPEN, 2L));
            storage.save(deferred, tx);
            storage.commitTransaction(tx);

            assertEquals(1, joinProjectOnce(storage, "dance-alpha", "dance-project"),
                    "the deferred child id conferred at the commit");
            assertEquals(1, joinProjectOnce(storage, "dance-explicit", "dance-project"),
                    "the explicit child id served");
            
```

(`XdStorageChildSearchJoinMatrixTest.idDanceLiveAndPostReopen` — all three orders,
both phases.)

### 5.4 The policies and the maintenance

- **Embedded children** (`StoreWithParentObject`): the fully working path — the join,
  the maintenance (a child's field change rides the parent's update and the parent's
  answer moves; the parent's delete silences the join),
  `XdStorageChildSearchJoinMatrixTest.maintenanceMovesAndSilences`.
- **Independent children** (`StoreAsClassObjects`, typically cascaded through
  `@XdStorageAutoSave`): the join attaches since this round — the class-index builder
  previously attached the join ONLY for the embedded children and silently dropped
  the independent ones forever (the silent-empty trap class; the red-before pins live
  in `XdStorageChildSearchJoinMatrixTest.independentCollectionChildrenJoin` /
  `.autoSaveCascadeJoin`). The save-time join and the deferred-id cascade serve
  (`.autoSaveCascadeJoin`).
- **The propagation (CHILDPROP 77, landed)**: the join follows the children's updates
  in BOTH directions — an independent child's own `update` refreshes the referencing
  parents (the FK-reverse tree lookup, one level, never a scan), and the parent's own
  re-save keeps the children's copies (the loaded AutoSave collection's id-only
  reference stubs resolve to the real records in the index-record build). Deleting a
  child through its own `delete` refuses loudly at the commit while the parent still
  references it (the FK veto — remove children through the parent's update). Pinned:
  `XdStorageChildSearchJoinMatrixTest` (the propagation pins, the matrix 14/14).

### 5.5 The durability and the MVCC

- The join survives the reopen, and a **torn parent search tree self-heals** at the
  first find (the 62 rebuild — §9.7) with the join answering again
  (`XdStorageChildSearchJoinMatrixTest.reopenAndTornRebuildServeTheJoin`).
- The MVCC posture of §8 applies through the join: the settled writes are exact
  (`XdStorageChildSearchJoinMatrixTest.mvccSettledWritesExact`); a staged foreign
  write can surface in a concurrent find (the documented READ COMMITTED posture).

### 5.6 The child join vs the FK navigation trees — when to use which

| | the FK navigation trees (EMBEDDING § Cascade save, foreign keys) | the child search join (this section) |
|---|---|---|
| The question it answers | "load the children of P" / "load the parent of C" | "find the parents whose children match a value" |
| The machinery | the front/reverse B+trees per relation (`enableForeignKeys`) | the flattened child copies inside the parent's index record |
| The direction | parent ↔ child by identity | parent ← filter by the children's indexed values |
| The vetoes | the referential-integrity vetoes at commit | none |
| The declaration | `@XdStorageAutoSave` + `@XdStorageParentObject` | `childrenIndexes` on the parent's index + the child's own index |

The two families coexist: the FK trees navigate what exists; the child join finds by
what the children contain. Declaring `childrenIndexes` does NOT enable the FK
enforcement, and the FK relation does NOT make the join work — they are declared
separately.

## 6. The enum semantics — read this before indexing an enum

An enum field is stored with its **constant name**; the tree's order is
**alphabetical by name, never the declaration order** (`DONE < IN_PROGRESS < TODO`
for the task lifecycle — the task-70 record). The query contract, exactly as the
engine answers today:

```java
assertEquals(2, find(storage, Task.class, "by_status",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)).size(),
        "the enum constant form");
assertEquals(2, find(storage, Task.class, "by_status",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "TODO")).size(),
        "the name-string form — the same records");
```

- **EQUALS answers both forms** — the enum constant and its `.name()` string, live
  and after a reopen (`XdStorageEnumCriterionReproTest.enumCriterionRepro_BothShapes`,
  task [70](tasks/2.2.0/70-searchfixes.md)).
- **IN answers BOTH forms** (ENUMBOUNDS 73: the elements compare through the same
  ladder as EQUALS — the constant list and the name-string list answer the same
  records, live and after a reopen):

```java
            assertEquals(4, count(storage, Task.class, "by_status", new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.IN,
                    Arrays.asList(TaskStatus.TODO, TaskStatus.IN_PROGRESS, TaskStatus.DONE))),
                    "the whole set answers through the enum IN");
            assertEquals(4, count(storage, Task.class, "by_status", new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.IN,
                    Arrays.asList("TODO", "IN_PROGRESS", "DONE"))),
                    "the name-string IN list answers the same records (the ladder — task 73)");
            
```

- **RANGE bounds refuse LOUDLY in BOTH forms** (ENUMBOUNDS 73): the tree orders the
  enum keys by NAME alphabetically while the enum's natural `compareTo` orders by
  declaration ordinal — a range answer depends on which order the caller expects, so
  the engine refuses instead of guessing (before 73 the enum-object bounds answered
  silently empty — the walk's name order and the record filter's ordinal order
  disagreed):

```java
            // RANGE bounds refuse LOUDLY on an enum index in BOTH forms (ENUMBOUNDS 73):
            // the tree orders the enum keys by NAME alphabetically while the enum's
            // natural compareTo orders by declaration ordinal — a range answer depends
            // on which order the caller expects, so the UNNAMED-ORDER bounds refuse
            // instead of guessing (ENUMRANGE 01 named the order in the API: byName /
            // byOrdinal — see the enum-range blocks below). The one-sided range bounds
            // keep refusing — no order form exists for them. EQUALS / IN serve both
            // forms. EXSURF 78: the range refusal = an OPERATION failure — the checked bucket
            org.junit.jupiter.api.Assertions.assertThrows(
                    io.github.xdstorage.exceptions.XdStorageException.class,
                    () -> count(storage, Task.class, "by_status", new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.GT, TaskStatus.DONE)),
                    "the enum-object range bound refuses loudly — the orders disagree (task 73)");
            org.junit.jupiter.api.Assertions.assertThrows(
                    io.github.xdstorage.exceptions.XdStorageException.class,
                    () -> count(storage, Task.class, "by_status", new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.GT, "DONE")),
                    "the string range bound refuses loudly — the same refusal in both forms");
            
```

**RANGE with the order NAMED IN THE API serves** (ENUMRANGE
[2.3.0/01](tasks/2.3.0/01-enum-range-api.md)). Two orders — the caller picks one,
the engine never guesses:

- `XdStorageEnumRange.byName(from, to)` — the **NAME-alphabetical order**, the
  tree's own order: the pure bounded walk (the fastest form; both bounds = two
  constants of one enum class or two name strings, ONE form per range);
- `XdStorageEnumRange.byOrdinal(from, to)` — the **declaration-ordinal order**
  (the enum's natural `compareTo`): a per-record fetch-filter over the
  name-ordered walk — the scan-shaped plan, labeled by `explain()`;
  both bounds = two constants of ONE class.

```java
            // [guide: enum-range-byname]
            // byName = the NAME-alphabetical bounded walk (the tree's own order):
            // DONE < IN_PROGRESS < TODO — the inclusive [DONE..TODO] covers all three names
            assertEquals(4, count(storage, Task.class, "by_status", new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN,
                            XdStorageEnumRange.byName(TaskStatus.DONE, TaskStatus.TODO))),
                    "byName = the name-alphabetical walk — the tree's own order");
            // [guide: enum-range-byname]
            // [guide: enum-range-byordinal]
            // byOrdinal = the DECLARATION-ordinal fetch-filter over the walk (the
            // scan-shaped plan in explain()): TODO(0)..IN_PROGRESS(1) = 3 records
            assertEquals(3, count(storage, Task.class, "by_status", new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN,
                            XdStorageEnumRange.byOrdinal(TaskStatus.TODO, TaskStatus.IN_PROGRESS))),
                    "byOrdinal = the declaration-ordinal filter — TODO and IN_PROGRESS");
            // [guide: enum-range-byordinal]
            // [guide: enum-range-refuse]
            // the ambiguous plain-form bounds refuse loudly — the message names the forms
            org.junit.jupiter.api.Assertions.assertThrows(
                    io.github.xdstorage.exceptions.XdStorageException.class,
                    () -> count(storage, Task.class, "by_status", new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN, new XdStorageRange("DONE", "TODO"))),
                    "the unnamed-order range refuses naming byName/byOrdinal");
            // [guide: enum-range-refuse]
```

The mixed bound forms (a constant on one end, a string on the other), the
cross-class bounds and the numeric bounds refuse at construction; the numeric
bounds over an enum tree keep the 2.2.0 loud refusal (the genuinely foreign
types). The one-sided range bounds (`GT`/`GTE`/`LT`/`LTE` over an enum) keep
refusing — no order form exists for them.

The practical recipe: **filter enums by EQUALS and IN** (both bound forms serve);
range answers name the order in the API (`byName`/`byOrdinal`); ORDER BY over a
single-value answer orders the ties by id. The runner pins the landed behavior
(`SearchGuideExamplesTest.enumEqualsAnswersBothForms`, `.enumRangeBoundsAreNotServed`,
`.enumRangeExplicitOrdersServe`).

## 7. Null values

A record whose indexed field is `null` is **not in the index** — the write side skips
it, and no criterion counts it. The record itself is intact:

```java
assertEquals(1, count(storage, Doc.class, "code_idx",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "700")));
final IXdStorageTransaction all = storage.beginTransaction(60_000L);
assertEquals(2, storage.load(Doc.class, all).size(),
        "the null-code record is not in the index — but the data side serves it");
all.rollback();
```

(`XdStorageSearchCoverageMatrixTest.nullIndexedValues_SkippedFromSearch_TheLoadsServe`.)
A null-valued field that should be searchable is a modeling decision — index a
non-null projection of it, or find those records through the full load + a predicate.

## 8. The MVCC posture — what a concurrent find may include

**Search fetches are READ COMMITTED over uncommitted foreign writes.** A `find`/`count`
evaluates the entries through the live search tree and serves each match's record — a
record **staged** by another transaction can appear in the results (and the count)
before its commit lands. The committed-state guarantee is exact after the writer
settles (the commit or the rollback); for strictly-committed accounting under
concurrent writers, count after the writers settle, or re-read the matched ids in a
fresh transaction. (The posture is the maintainer's documented decision — 4d1482e,
mirrored in [EMBEDDING.md](EMBEDDING.md) § Transactions; the finding and the probe =
[71](tasks/2.2.0/71-search-coverage.md), where the lead stays `@Disabled` with the
marker.)

What is exact, and pinned green in the same class:

```java
// tx B stages a same-status task and rolls back — nothing inflates
final IXdStorageTransaction staged = storage.beginTransaction(60_000L);
final Task abandoned = new Task();
abandoned.setId(9L);
abandoned.setTitle("abandoned");
abandoned.setStatus(TaskStatus.TODO);
storage.save(abandoned, staged);
staged.rollback();
assertEquals(2, count(storage, Task.class, "by_status",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)),
        "the rollback added nothing");

// tx B': stage + commit — the record joins the answers
final IXdStorageTransaction committed = storage.beginTransaction(60_000L);
final Task real = new Task();
real.setId(10L);
real.setTitle("real");
real.setStatus(TaskStatus.TODO);
storage.save(real, committed);
storage.commitTransaction(committed);
assertEquals(3, count(storage, Task.class, "by_status",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)),
        "the committed record joins the count");
```

(`XdStorageSearchMvccCompatTest` — the sibling cells; the rollback never inflates, the
commit joins. A rolled-back write also leaves **no index dirt**:
`XdStorageSearchPolicyLifecycleTest.rollback_NoIndexDirt`.)

## 9. The lifecycle recipes

Each recipe = the runnable snippet + the pinned expectation. The storage in all of
them is the task-manager domain of §2.

### 9.1 An index on an empty class

```java
assertEquals(0, find(storage, Task.class, "by_status",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)).size(),
        "the empty tree answers empty — not an error, not a scan");

final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
final Task first = new Task();
first.setId(1L);
first.setTitle("first");
first.setStatus(TaskStatus.TODO);
storage.save(first, tx);
storage.commitTransaction(tx);

assertEquals(1, find(storage, Task.class, "by_status",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)).size(),
        "the first record is indexed");
```

(`XdStorageSearchCoverageMatrixTest.emptyTree_FindAnswersEmpty`.) You may query a
class that has no records yet; the first write joins the index.

### 9.2 An index added to an existing class

Change the annotations (add `@XdStorageObjectSearchIndex`), reopen the folder with the
new code, and run the structure update — the engine detects the persisted-structure
drift, registers the built-in re-indexer and rebuilds the index records:

```java
List<IXdStorageStructureUpdater> executed = storage.executeStructureUpdate(Task.class);
```

`XdStorageSearchIndexStructureUpdater` is built in and registers automatically during
the structure check (no manual registration needed). The end-to-end run is pinned:
`XdStorageSearchReindexEndToEndTest` — save with no index → add the annotation → the
pre-update finds answer empty → the update reports the re-indexer → the
EQUALS/GTE/IN finds serve the pre-existing records (SRCHREINDEX
[74](tasks/2.2.0/74-search-reindex-e2e-pin.md)). The change-detection and the
updater-ledger mechanics are pinned by `XdStorageSchemaEvolutionTest` (T-3a). The
reopen durability over a dual-classloader entity is the filed tail
[2.3.0/03](tasks/2.3.0/03-btreeid-string-identity.md).

### 9.3 update / delete — no ghosts

```java
final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
final Task task = storage.load(Task.class, 1L, tx);
task.setStatus(TaskStatus.DONE);
storage.update(task, tx);
storage.commitTransaction(tx);

assertEquals(1, count(storage, Task.class, "by_status",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)),
        "one TODO remains — the moved entry left the old value");
assertEquals(1, count(storage, Task.class, "by_status",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.IN_PROGRESS)),
        "the untouched record keeps its entry");
assertEquals(2, count(storage, Task.class, "by_status",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.DONE)),
        "the moved entry serves under the new value");
```

The renamed record answers under the new value and stops answering under the old one —
no duplicate, no ghost. Deletion removes the entry in the same transaction; the
untouched records keep theirs
(`XdStorageSearchPolicyLifecycleTest.classObjects_UpdateWithoutGhosts`,
`.singleObject_DurableFind_UpdateDelete` — both storage policies).

### 9.4 delete — the entry leaves the index

```java
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Task doomed = new Task();
            doomed.setId(4L);
            storage.delete(doomed, tx);
            storage.commitTransaction(tx);

            assertEquals(0, count(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.DONE)),
                    "the deleted record is out of the index");
            assertEquals(3, count(storage, Task.class, "by_status", new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.IN, Arrays.asList(
                            TaskStatus.TODO, TaskStatus.IN_PROGRESS, TaskStatus.DONE))),
                    "the untouched records keep their entries");
            
```

(`XdStorageSearchPolicyLifecycleTest.singleObject_DurableFind_UpdateDelete` — the
delete cell, both storage policies.)

### 9.5 rollback — no dirt

```java
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Task ghost = new Task();
            ghost.setId(9L);
            ghost.setTitle("ghost");
            ghost.setStatus(TaskStatus.TODO);
            storage.save(ghost, tx);
            storage.rollbackTransaction(tx);

            assertEquals(2, count(storage, Task.class, "by_status",
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)),
                    "the rolled-back record never entered the index");
            
```

A save that ends in `rollback()` never entered the index; the committed records keep
answering (`XdStorageSearchPolicyLifecycleTest.rollback_NoIndexDirt`).

### 9.6 reopen — the index is durable

```java
assertEquals(2, count(storage, Task.class, "by_status",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)),
        "the index serves after the restart");
```

The search state survives the close/open cycle on both storage policies
(`XdStorageSearchPolicyLifecycleTest.singleObject_DurableFind_UpdateDelete`;
the CANYAML-form files read and search after the reopen —
`XdStorageSearchMvccCompatTest.canyamlFiles_ReadAndSearch_TheFastPathTransparent`).

### 9.7 A torn search tree self-heals at the first find

The crash can truncate a search-tree header. **The first `find()` detects the torn-IO
family and rebuilds the tree pair from the data fragments** — walk-first (a destroyed
*data* side still refuses loudly; the trees are the derivable side), the pair rule
(either tree torn = both reset), durable across the following reopens:

```java
assertEquals(2, count(storage, Task.class, "by_status",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)),
        "the first find detects the torn tree and rebuilds it from the data");
```

(`XdStorageSearchPolicyLifecycleTest.tornPair_TheRebuildServes_TheSameSession`, task
[62](tasks/2.2.0/62-search-tree-rebuild.md); the power-loss matrix row in
[EMBEDDING.md](EMBEDDING.md) § After a power loss carries the same contract.) No
manual repair, no backup restore for the search side — the data fragments are the
truth. **The read-only MOUNT is the one exception** (2.3.0/31): it never performs the
heal — the rebuild would write tree files beside the live writer — and answers the
query by the deferred scan instead, with the heal left to the writer's next open
(§ The lifecycle recipes in [AGENT-ACCESS-GUIDE.md](AGENT-ACCESS-GUIDE.md) carries the
mount posture).

### 9.8 The journal posture

The commit journals (the data journal, the id-index journal — both default ON; the
search-key journal, `searchIndexJournalWrites`, default OFF in 2.2.0) live under
`data/<Class>/journal/`. The search-key journal replay is unit-pinned
(`XdStorageSearchIndexJournalTest` — add/delete/idempotent/split-rebalance replays) and
its durability contract honors `durableWrites`
(`XdStorageSearchJournalDurabilityPinTest`, task 48). The posture statement, exactly:
**the search trees are derivable from the data records (the rebuild path), so a journal
loss is never data loss — the journal is an accelerator over a derivable structure**
([EMBEDDING.md](EMBEDDING.md) § Files and durability).

## 10. The worked example — the task manager, end to end

One small domain carried through the whole flow: declare (§1), save and search (the
enum forms, §5), move a task (§8.3), reopen (§8.6). The full walkthrough, in two
blocks:

```java
final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
for (final Object[] t : new Object[][]{
        {1L, "write the guide", TaskStatus.TODO},
        {2L, "review the pins", TaskStatus.TODO},
        {3L, "file the matrix", TaskStatus.IN_PROGRESS},
        {4L, "ship 2.1", TaskStatus.DONE}}) {
    final Task task = new Task();
    task.setId((Long) t[0]);
    task.setTitle((String) t[1]);
    task.setStatus((TaskStatus) t[2]);
    storage.save(task, tx);
}
tx.commit();

// the board: every task, IN over the enum constants = the whole set
final IXdStorageTransaction query = storage.beginTransaction(60_000L);
final long total = storage.count(Task.class, "by_status",
        new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                IXdStorageCriterionOperator.IN, Arrays.asList(
                        TaskStatus.TODO, TaskStatus.IN_PROGRESS, TaskStatus.DONE)), null), query);
query.rollback();
assertEquals(4, total, "the whole set answers through the enum IN");
// how many are still open? (the enum constant or its name — both answer)
assertEquals(2, count(storage, Task.class, "by_status",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "TODO")));
```

```java
// a task moves on: TODO → DONE (the index entry moves with it)
final IXdStorageTransaction work = storage.beginTransaction(60_000L);
final Task done = storage.load(Task.class, 1L, work);
done.setStatus(TaskStatus.DONE);
storage.update(done, work);
storage.commitTransaction(work);

assertEquals(1, count(storage, Task.class, "by_status",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.TODO)),
        "one TODO left");
assertEquals(2, count(storage, Task.class, "by_status",
        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, TaskStatus.DONE)),
        "two DONE now — the moved entry serves");
```

Between the two blocks the storage is closed and reopened from the same folder — the
second block answers from the restarted storage (the durability, §9.6). The whole flow
runs as `SearchGuideExamplesTest.taskManagerWalkthrough`.

## 11. The sources — every claim's pin

The guide and the coverage matrix are two views of one truth. The pins, by claim:

| Claim | Pinning test |
|---|---|
| EQUALS parity: `count == find == brute-force`, case-sensitive | `XdStorageSearchCoverageMatrixTest.equalsCells_TheParity` · `XdStorageMixedParityReproTest.mixedParity_CountEqualsFindEqualsBruteForce` · `XdStorageSearchPropertyTest` (randomized) |
| RANGE bounds inclusive/exclusive; BETWEEN degenerate; IN dedup/empty; null bounds loud | `XdStorageRangeSearchQueryTest.openAndClosedBoundCombinations` · `.betweenSemantics` · `.inSemantics` · `.nullsNeverSatisfyRangeOperators` · `.mixedTypeFailsLoudly` |
| RANGE bounds on the numeric-looking and the mixed trees | `XdStorageSearchCoverageMatrixTest.homogeneousNumericRange_TheBoundsSemantics` · `.mixedTreeRange_TheTreeOrderSemantics` |
| IN = the union of the per-value EQUALS | `XdStorageSearchCoverageMatrixTest.inCell_MatchesThePerValueEquals` |
| ORDER BY / offset / limit / LIMIT 0; the pushed-down limit | `XdStorageQueryShapingTest` (all four methods) · `XdStorageSearchCoverageMatrixTest.shapingCells_ThePagingAndOrder` |
| AND: the primary + the field criterion; the composite AND/OR/NOT | `XdStorageRangeSearchQueryTest.compositionWithChildAndCompositeCriteria` |
| enum: EQUALS both forms; the name-alphabetical tree order | `XdStorageEnumCriterionReproTest.enumCriterionRepro_BothShapes` · [70](tasks/2.2.0/70-searchfixes.md) (the record) · the runner's `.enumEqualsAnswersBothForms` |
| enum: IN-constants serve; IN-strings empty; RANGE not served (the loud string-bound refusal) | the runner `.enumRangeBoundsAreNotServed` (fresh) · filed: [73](tasks/2.2.0/73-search-enum-bounds.md) |
| the mixed ladder: the same-type path → the numeric pair → the string fallback | `XdStorageSearchIndexKey.compareValues` (the 70 fix) · the runner `.numericFormMatchesAcrossTypes` |
| the foreign-typed seek = the empty, both formats | `XdStorageMixedTypeSeekPinTest` (all three) · [39](tasks/2.2.0/39-multi-index-point-search.md) |
| null values skip the search, the load serves | `XdStorageSearchCoverageMatrixTest.nullIndexedValues_SkippedFromSearch_TheLoadsServe` |
| the empty tree answers empty; the first record is indexed | `XdStorageSearchCoverageMatrixTest.emptyTree_FindAnswersEmpty` · the runner `.indexOnEmptyClassAnswersEmpty` |
| the policies × lifecycle: update/delete no ghosts; the SingleObject contract; rollback; reopen | `XdStorageSearchPolicyLifecycleTest` (all four methods) |
| the torn tree self-heals at the first find | `XdStorageSearchPolicyLifecycleTest.tornPair_TheRebuildServes_TheSameSession` · [62](tasks/2.2.0/62-search-tree-rebuild.md) · EMBEDDING § After a power loss |
| unicode keys; the CANYAML files read and search | `XdStorageSearchMvccCompatTest.unicodeKeys_IndexedAndFetched` · `.canyamlFiles_ReadAndSearch_TheFastPathTransparent` |
| the MVCC posture: the search fetches READ COMMITTED; the settled writes exact | 4d1482e (the maintainer's decision, mirrored in EMBEDDING § Transactions) · `XdStorageSearchMvccCompatTest` · the runner `.mvccSettledWritesAreExact` |
| the search-key journal replay; the durability honor | `XdStorageSearchIndexJournalTest` · `XdStorageSearchJournalDurabilityPinTest` (task 48) |
| the structure-update machinery (the re-index path) | `XdStorageSchemaEvolutionTest` (T-3a); the end-to-end pin filed: [74](tasks/2.2.0/74-search-reindex-e2e-pin.md) |
| the query plans (seek / walk / scan, the fallback reasons) | `XdStorageQueryPlanTest` · [DECISION-GUIDE.md](DECISION-GUIDE.md) § Query plans |
| the child join: the ANY semantics + the dedup; the ladder normalization (CHILDGAPS [76](tasks/2.2.0/76-child-criterion-gaps.md)); the loud unknown-name/class/field validation; the id dance; the embedded maintenance; the independent attach (the policy gate fixed this round); the AutoSave cascade; the reopen + the torn rebuild; the MVCC settled cells; the propagation (both directions, CHILDPROP [77](tasks/2.2.0/77-child-join-propagation.md)); the FK-veto loudness on the child-alone delete | `XdStorageChildSearchJoinMatrixTest` (the child-join probe matrix, SRCHCHILD [75](tasks/2.2.0/75-child-search-guide.md)) · the runner's `.childJoin*` methods |
| the propagation caveat (until CHILDPROP 77 landed): the child-alone update left the parent's copy stale; the parent-update path dropped the copies | FIXED in [77](tasks/2.2.0/77-child-join-propagation.md) — the FK-reverse-tree refresh + the reference-stub resolution; the pins red→green in the same matrix |
| the FK navigation trees vs the child join (the disambiguation) | [EMBEDDING.md](EMBEDDING.md) § Cascade save, foreign keys · [75](tasks/2.2.0/75-child-search-guide.md) |

**Everything in this guide is pinned.** The two claims that cite the runner (not the
70/71 estate) are marked "fresh" — the runner IS a suite test, so they are pinned too;
the follow-up tasks [73](tasks/2.2.0/73-search-enum-bounds.md) and
[74](tasks/2.2.0/74-search-reindex-e2e-pin.md) own the engine-side decisions and the
end-to-end re-index pin. When a pin changes, this guide changes with it.
