# XdStorage

**XdStorage** is an embedded, file-backed **object storage for Java**. Plain JavaBeans/POJOs annotated with a
small set of annotations are persisted into a folder of human-readable files with **ACID transactions, MVCC
snapshot reads, secondary and child indexes, a criteria-based search engine, triggers, and pluggable on-disk
formats** (YAML, XML). There is no server, no native code and no external dependency to operate — the whole
database lives next to your application, in one folder you can back up with `cp -r`. And because the
format is readable, the database is **directly machine-readable too** — grep it in a script, diff it in a
code review, commit it as a test fixture, or point an AI agent at it with no transformation layer in
between.

**What it is not for, equally plainly:** it is not a hot-write KV store — the measured window is
10⁴–10⁵ records per class with ~10k journaled write-tx/s and microsecond indexed reads
(0.13 ms/tx flat to 5·10⁴ objects; a cold full scan of 50k records takes 1.33 s; heap ≈ working set);
the on-disk format is reviewable text, not compact binary; one process owns the folder — no network
protocol, no shared-memory mode. The measured decision table:
[DECISION-GUIDE § The sweet spot](docs/DECISION-GUIDE.md#the-sweet-spot-honestniche-23017).

## Quick start

```java
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import java.util.Collection;

// 1. Open (or get) a named storage in a folder. YAML is the default format.
IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("mydb", "./data/mydb", 250, FilesFormat.YAML);

// 2. All operations run inside a transaction.
Ship ship = new Ship();
ship.setName("Alpha");
IXdStorageTransaction tx = storage.beginTransaction(15000L);   // 15 s timeout
try {
    ship.setTonnage(100);
    ship.addCrewMember(new CrewMember("Pilot"));

    storage.save(ship, tx);            // insert; the id is generated and set on the object
    tx.commit();
} catch (Throwable t) {
    tx.rollback();
    throw t;
}

// 3. Read it back by id, or find it with the search engine.
IXdStorageTransaction readTx = storage.beginTransaction();
try {
    Ship loaded = storage.load(Ship.class, ship.getId(), readTx);

    Collection<Ship> found = storage.load(Ship.class, "ship_idx",
            new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.EQUALS, "Alpha"), null), readTx);

    readTx.commit();
} catch (Throwable t) {
    readTx.rollback();
    throw t;
}

// 4. Release the storage (unregisters it from the provider and stops its threads).
storage.shutdown();
```

The asserted end-to-end lifecycle lives in the green
[`QuickstartTest`](examples/quickstart/src/test/java/quickstart/QuickstartTest.java)
(open → bulk save → indexed query → commit → **reopen from disk** → load again → shutdown);
range operators (`GT`/`GTE`/`LT`/`LTE`/`BETWEEN`/`IN`), `ORDER BY`/`LIMIT`/`OFFSET` and
`count()` work on the same query type — the test asserts them before and after the reopen.
In a query, the *primary criterion* evaluates against that index's primary value — the
**first** field in `indexFieldNames` (here the ship's `name`), not the object id. The imports
in the example are its complete set; the page's other snippets add
`io.github.xdstorage.search.query.{XdStorageRange, XdStorageQueryPlan}`, `java.util.Arrays`,
the annotation package `io.github.xdstorage.annotations.*`, and
`io.github.xdstorage.XdStoragePolicy` for the storage-policy examples.

**Query plans** (`storage.explain(Class, indexName, query)`): see the path the engine would
take **before** running the query — `INDEX_SEEK` (an `EQUALS` primary criterion on the
search tree), `INDEX_RANGE_WALK` (a `GT`/`GTE`/`LT`/`LTE`/`BETWEEN`/`IN` criterion on a
B+tree id-index class, with the bound shape reported) or `SCAN` (no criteria,
`NOT_EQUALS`/non-seekable criteria, an index tree not built yet, or the FP-1a fallback: a
range on a class whose **id index is Hash** degrades to a scan, with the reason in the
plan). The plan also lists which secondary criteria ride as post-filters and the active
`ORDER BY`/`LIMIT`/`OFFSET` shaping. Read-only: no records are materialized and no
transaction is required.

From Maven Central (Java 8+ bytecode; runtime dependencies: `slf4j-api` and `commons-lang3` only —
no logging backend ships, bind your own):

```xml
<dependency>
    <groupId>io.github.xdstorage</groupId>
    <artifactId>xdstorage</artifactId>
    <version>2.2.1</version>
</dependency>
```

The latest main is built from source with `mvn install`.

On a JDK the engine compiles the wrapper classes it needs itself (when each entity class is
first used, into `./gencode`). To run on a **JRE**, or from a read-only working directory,
generate them while the application is built — the `xdstorage-codegen-maven-plugin` does it
([EMBEDDING § Running on a JRE](docs/EMBEDDING.md#running-on-a-jre)).

## What's new in 2.2.0

- **The exception surface is a contract.** `save`/`update`/`load`/`delete` throw only the
  checked `XdStorageException`; `commit`/`rollback` throw only the unchecked
  `XdStorageRuntimeException`; collection loads answer empty, never null — the catch →
  rollback flow works by construction, enforced at one provider boundary (EXSURF 78).
- **The search-semantics wave.** Enum criteria answer BOTH forms — the constant and the
  name string — for EQUALS and IN, and RANGE refuses loudly in both (73). The child-search
  join (find parents through a value on their children) works for every storage policy (75),
  normalizes like the primary path (76) and follows the children's updates in both
  directions (77) — [SEARCH-GUIDE §5](docs/SEARCH-GUIDE.md#5-searching-through-children).
- **Self-healing indexes.** A torn id-index opens repaired (55); a torn search tree rebuilds
  itself at the first find (62); adding an index annotation to an existing class actually
  re-indexes the existing records (74). The derivable structures are self-service.
- **Run on a JRE.** Wrappers generate at build time (the Maven plugin or the CLI — both
  published to Central): no JDK, no `./gencode`, a read-only working directory is fine, and
  the cold start is 2× faster without runtime codegen (FP-3/08).
- **The operations CLI on Maven Central.** One shaded jar (`xdstorage-tools`), 19 subcommands,
  the uniform 0/1/2/3 exit contract, `--json` (56) — beside `backupTo(Path)` (15),
  `schema-diff`/`migrate` (17), the data-level `data-diff` (15), the agent adoption
  walkthrough script (57) and the interactive `shell` (14): one session over one open
  storage — status/classes/schema/find/get/count/export/verify/backup, edit behind
  `--write` (read-only by default).
- **Folders that survive the real world.** `atomicCommits` ON: a crash mid-commit is
  all-or-nothing (50); storage-relative paths: a `cp -r` of a closed folder stands alone
  anywhere (52); canonical space-indented YAML every standard tool reads (53); strings with
  line breaks round-trip (40); UUID/`java.time` fields persist and index (41).
- **The agent line.** The trust gate (only the opened folder's declared classes resolve;
  `trustedClasses` for the subtypes — 37/61), the honest live inspect (`journalRecords` +
  `estimatedRecords` — 59), and the memory-store surface
  ([GUIDE § XdStorage as an agent memory store](docs/GUIDE.md)).
- **The measured state** ([bench220-final](docs/perf/bench220-final-2026-12/walls-digest.md),
  the RC candidate): **point_warm 3.42M ops/s, search 531k ops/s, write_heavy 11.72k ops/s,
  batch 31.9k ops/s** at 5k records; the FK writes flat in the tree size (the keyed descent);
  20 optimization claims re-stated on the final tree, zero regressions.

## When to take it

- Your data is naturally an **object graph of JavaBeans** — documents with children, catalogs, sessions,
  configs, work queues, domain events — and a mapping layer (JDBC/ORM) is exactly the overhead you are
  trying to delete.
- Scale fits **10⁴–10⁵ objects per class** (a few GB of folder at most; the measured working-set cost is
  ~1.4–2 KB heap per object).
- Writes run **~10³ transactions/s** journaled (measured ~3.1k–8.1k tx/s on the canonical shapes,
  the small-write cost flat across the design point); reads are point-lookup-heavy (indexed reads
  measure 10³–10⁵ ops/s).
- **Operability matters**: files you can `cat`, `grep` and diff in code review, `cp -r` backups while
  closed, no DBA, no native library, Java 8 bytecode.
- **Test fixtures and golden data** stored as YAML — committed, diffed and reviewed in git next to
  the code that asserts them ([GUIDE § the readable-on-disk
  story](docs/GUIDE.md#the-readable-on-disk-story-fixtures-review-and-machine-readable-storage)).
- You want **ACID + snapshot reads + triggers without a server** — ORM-like semantics without ORM's
  runtime cost and schema.

## When not (yet)

- You need **>10³ writes/s sustained**, multi-GB or heap-independent datasets → RocksDB / MapDB.
- **Multiple processes** must share one store (a folder is exclusively locked) → Chronicle Map, or put a
  server in front.
- You need **SQL, joins, analytics** → H2 / SQLite. (The full-text search landed in 2.3.0: the word-family matching with fuzzy correction and BM25 ranking; for phrase/proximity queries and the Lucene analyzer ecosystem, stay with Lucene.)
- You run **Graal native-image** — not tested: the wrappers can be generated at build time since
  2.2.0, which removes the compiler from the picture, but the native-image leg has not been run
  ([2.2.0/08](docs/tasks/2.2.0/08-fp3-jre-aot.md)). **JRE-only containers are fine**: generate the
  wrappers at build time and no JDK is needed at runtime
  ([EMBEDDING § Running on a JRE](docs/EMBEDDING.md#running-on-a-jre)).
- You require multi-year vendor-support guarantees — a young single-maintainer project; judge the
  1,300+-test suite, the published benchmark runs and the known-flakes documentation on their merits.

## How it compares

| | Model | Transactions | What you build yourself |
|---|---|---|---|
| **XdStorage** | annotated POJO graphs | ACID 2PC, MVCC snapshots, triggers run inside the commit | nothing — the annotated class *is* the schema |
| H2 / SQLite / HSQLDB | relational | full ACID | schema + a JDBC/ORM mapping layer |
| MapDB | `Map`/`Set` over a pluggable store | optional ACID | serialization, indexing, query layer |
| Xodus | KV snapshots + entity store | ACID, MVCC | the object-graph layout; typed queries live in a separate layer |
| EclipseStore | native Java object graphs | lazy load/save, no query or MVCC layer | indexing, querying |
| RocksDB | LSM key-value, `byte[]` | atomic write batches only | the entire object/query layer (+ a JNI dependency) |

The full table (LMDB, Chronicle Map, H2 MVStore), the sourced order-of-magnitude numbers and the
"where it wins / where it loses" analysis: [docs/DECISION-GUIDE.md](docs/DECISION-GUIDE.md).

**Deploying / enabling / configuring (for the evaluating teams)**: the full operational
guide — [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md): the artifacts and the bare-JRE
guarantees, the embedded quick start, the tools jar (CLI/sidecar/MCP/shell), the agent
ecosystem (run_all), the KB bootstrap, the prod checklist.

## The honest limitation: write throughput

Writes were the project's known weak spot — measured, and **the fix has landed in 2.1.0**
(journals for the data files, the id index and the search keys, with a checkpoint on clean
shutdown): the small-write cost is now **flat 0.13–0.27 ms/tx from 10³ to 5·10⁴
objects** (it degraded linearly to 64.9 ms/tx at 5·10⁴ before), and the canonical write shapes
measure **~3.1k tx/s journal-off / ~8k tx/s journal-on** on data-heavy writes (was 348/370;
the 2.6× journal ratio re-confirmed on the 2026-11-21 baseline). That is still one to two orders
below raw KV stores, and two frontiers remain: **concurrent** write throughput on the heavy
indexed shapes (10 writers measure 121–158 tx/s aggregate — the 2.0.x convoy is fixed, the
per-writer cost is the frontier), and **relation writes**: foreign-key maintenance costs above FK-off but
FLAT in the tree size since the keyed descent; the head-to-head v2.1.5 → 2.2.0 fresh
pair (the same JMH instrument, docs/perf/bench-220-h2h-2026-12/): cascade-save
**×2.2–2.5**, child delete **×1.2–1.3**, parent update **×1.2–1.4** (the historical
19.7–24.2× / 12.4–19.1× / 1.25–1.35× rows = the older-era claims — see
[BENCHMARKS-HISTORY.md](docs/BENCHMARKS-HISTORY.md))
is fixed; 160.3× → 19.7× at 100k relations) — enable FK for integrity, not for hot write
loops. The indexed save+delete shape carried a
-24% correctness-wave cost on the 2026-11-21 baseline set (the JMH scenario; attributed
honestly in BENCHMARKS.md § the honest delta).
**The analysis, design, and measurements are public**:
[docs/history/W4-DESIGN.md](docs/history/W4-DESIGN.md),
[docs/perf/w4a-write-scaling.md](docs/perf/w4a-write-scaling.md), the full before/after
canonical delta in [docs/BENCHMARKS.md](docs/BENCHMARKS.md). Also know before adopting:
**by default the base = process-crash-safe only: a power loss loses the recent commits** (the power-loss safety = opt-in, `durableWrites(true)`, ~95× write cost on the canonical shape —
fsync binds; by default commits are process-crash-safe, and a clean shutdown checkpoints every
journal). Every limit, with numbers:
DECISION-GUIDE § ["Where XdStorage loses today"](docs/DECISION-GUIDE.md#where-xdstorage-loses-today-read-before-committing).

## The full guide

The deep reference moved out of this README — [docs/GUIDE.md](docs/GUIDE.md) carries it, section for
section. **The API reference is the javadoc**: the facade javadoc
(`IXdStorage`/`IXdFileStorage`/`XdStorageProvider`) mirrors the EMBEDDING.md contract — the
thread-transaction binding, rollback-only marks, deferred-id timing and folder-lock rules are
documented on the methods themselves — and the published jar's pages live at
`https://javadoc.io/doc/io.github.xdstorage/xdstorage/latest`. The build enforces the coverage:
`mvn javadoc:javadoc -Ddoclint=missing` must stay green, and the release profile fails on any
javadoc warning. Guide contents:

- [Features at a glance](docs/GUIDE.md#features-at-a-glance) — the complete capability list.
- [Terminology](docs/GUIDE.md#terminology) — the glossary every page conforms to.
- [Defining the data model](docs/GUIDE.md#defining-the-data-model) — entity rules, storage policies,
  the primary id index, search indexes, field properties, cascade save (`@XdStorageAutoSave`),
  [foreign keys and the secondary
  keys](docs/GUIDE.md#foreign-keys-and-the-secondary-keys), parent references and lazy children.
- **[MODEL-GUIDE](docs/MODEL-GUIDE.md)** — the practitioner's companion to the data model: the
  contracts and the traps compiled from the real application rounds — the collection-population
  contract, the cross-transaction links, the reference hydration, the stale-wrapper trap, the
  trap ledger, the model author's checklist.
- [Opening and closing a storage](docs/GUIDE.md#opening-and-closing-a-storage) — the provider registry,
  the exclusive folder lock, `XdStorageConfig`, `shutdown()` semantics.
- [Transactions](docs/GUIDE.md#transactions) — explicit transactions, timeouts, 2PC semantics,
  rollback-only (with first-cause capture: `getRollbackOnlyCause()` names who poisoned the transaction
  and the commit failure chains the root exception), derived transactions for triggers.
- [CRUD operations](docs/GUIDE.md#crud-operations) — save/has/load/update/delete and bulk forms.
- [The search engine](docs/GUIDE.md#search-engine) — criteria and operators, the plan/fallback matrix,
  `ORDER BY`/`LIMIT`/`OFFSET`/`count`, `explain()` query plans, and the cost model.
- [Triggers](docs/GUIDE.md#triggers) · [Identifier generation and
  observers](docs/GUIDE.md#identifier-generation-and-observers) · [Streaming reads and predicate
  filtering](docs/GUIDE.md#streaming-reads-and-predicate-filtering).
- [Serialization formats](docs/GUIDE.md#serialization-formats) — incl. [the readable-on-disk
  story](docs/GUIDE.md#the-readable-on-disk-story-fixtures-review-and-machine-readable-storage)
  (fixtures, review, AI agents) · [Structure updates (schema
  migration)](docs/GUIDE.md#structure-updates-schema-migration).
- [Operability: verify, backups, and after a power loss](docs/GUIDE.md#operability-verify-backups-and-after-a-power-loss)
  · [XdStorage as an agent memory store](docs/GUIDE.md#xdstorage-as-an-agent-memory-store) —
  the readable records, the read-only inspection, the trust boundary and the recovery
  recipe, with the operations CLI (`xdstorage-tools`). The whole adoption path — build
  from source → author the schema → write → generate the wrappers → drive the CLI — is
  one runnable walkthrough: `bash scripts/agent-lifecycle.sh`
  ([EMBEDDING § the agent adoption walkthrough](docs/EMBEDDING.md#the-agent-adoption-walkthrough-the-runnable-story)).
- [Concurrency model and internals](docs/GUIDE.md#concurrency-model-and-internals) ·
  [Performance](docs/GUIDE.md#performance) — the measured cost model and the tuning recommendations.
- [EMBEDDING.md](docs/EMBEDDING.md) — the operational contract: threads, statics, codegen, lifecycle,
  durability, compatibility matrix.
- [AGENTS-GUIDE.md](docs/AGENTS-GUIDE.md) — the AI-agent practical guide: the tools catalog with the
  pinned exit contract, reading `inspect --json` honestly (the live-count estimates), the trust model,
  the N-agent topology, the recovery recipes. Every fact = a pinned claim.
- [ROLE-RECIPES.md](docs/ROLE-RECIPES.md) — the compiled working patterns per role (the maintainer,
  the architect, the engine developer, the test engineer, the performance engineer, the technical
  writer, the agent-app developer): the recipes and the traps exercised by the real 2.1.x–2.2.0 rounds.

### The fast lane — the four experience documents (the quick onboarding)

The practitioner's accounts from the real applications (the task manager, the
task board, the solar-system universe — 560 records, 13 classes, the two- and
five-level FK chains): what is convenient, what surprised us, what to ask for,
with the recipes and the filed tasks.

- **[EXPERIENCE-MODEL](docs/EXPERIENCE-MODEL.md)** — defining the data model: the
  annotation pair relations, the silent traps (the getter-without-setter drop, the
  default embedded policy, ONE index per class), the population contract, the
  id-index choices, the change ritual.
- **[EXPERIENCE-APPS](docs/EXPERIENCE-APPS.md)** — writing applications: the service
  pattern (one operation = one transaction, the refusals before the first write),
  the transaction/thread rules, the bulk seeding, the rankings without a second
  index, the first-hour checklist.
- **[EXPERIENCE-DIRECT](docs/EXPERIENCE-DIRECT.md)** — the folder itself: the
  human-readable records, MODEL.yaml, the safe raw reads, the copy discipline, the
  repair with the hands, the failure drills.
- **[EXPERIENCE-TOOLS](docs/EXPERIENCE-TOOLS.md)** — the operations CLI: inspect as
  the truth anchor, the exit contract, describe/export-data on a foreign base, the
  parity-check recipe.

The engine asks surfaced by these documents are filed as
[tasks/2.3.0/11](docs/tasks/2.3.0/11-tools-cli-ergonomics.md) and
[tasks/2.3.0/12](docs/tasks/2.3.0/12-app-developer-asks.md); the deep model
contracts live in [MODEL-GUIDE](docs/MODEL-GUIDE.md); the agent-app developer's
skill: `.agents/skills/xdstorage-app-developer/`.

## Building and testing

```bash
mvn test           # full suite (unit + integration + stress), single surefire fork with -Xmx2g
mvn install        # build the jar and install it locally
mvn -Prelease -Dgpg.skip=true verify   # release-shaped build: binary + sources + javadoc jars
```

Notes:

- The build pins `--release 8` — post-JDK-8 API usage fails compilation even on a JDK 17 toolchain
  (the build itself enforces JDK 17+ / Maven 3.6.3+).
- Tested runtimes (CI): Temurin **17** (the full-suite gate on every push + the nightly ×3) and
  Temurin **21** (the quick-gate profile on pushes/PRs + the full suite nightly). The library
  bytecode remains `release=8`; 21 is also the runtime behind the canonical benchmark baseline
  (BENCHMARKS.md) — see docs/tasks/2.1.0/27-jdk21-ci-matrix.md.
- The task-57 agent-lifecycle scenario script runs as its own CI job (`agent-lifecycle` in
  `ci.yml`) on every push/PR and nightly — build-from-source → schema → fill → wrappers →
  CLI → the adverse checks, self-contained; a flaky run = triage (the asserts are
  deterministic). AGELIFECI, task 60.
- Test storages are created under `./target/`; stale storage folders from interrupted runs can pollute a
  re-run, so prefer `mvn clean test` when tests misbehave.
- The full suite is run in a single fork; rare stress flakes under extreme machine load are documented
  in [docs/history/FLAKY.md](docs/history/FLAKY.md).
- Releases are cut by pushing a `v*` tag (`.github/workflows/release.yml`); the procedure is
  [docs/history/RELEASE-PLAN.md](docs/history/RELEASE-PLAN.md).

## Project documentation

**The rule: one question — one document.** The frozen working documents of the finished
waves (the plans, the reviews, the designs) live in [docs/history/](docs/history/), each
with a FROZEN banner naming where its results live — they are not maintained.

| I want to… | read |
|---|---|
| store and read objects — the full reference | [GUIDE](docs/GUIDE.md) (the section index above) |
| define a data model without stepping on the traps | [MODEL-GUIDE](docs/MODEL-GUIDE.md) · [EXPERIENCE-MODEL](docs/EXPERIENCE-MODEL.md) |
| search, index and order properly | [SEARCH-GUIDE](docs/SEARCH-GUIDE.md) |
| write an application on it, fast | [EXPERIENCE-APPS](docs/EXPERIENCE-APPS.md) · the [app-developer skill](.agents/skills/xdstorage-app-developer/SKILL.md) |
| embed it: the lifecycle, the threads, the durability, the JRE | [EMBEDDING](docs/EMBEDDING.md) |
| know whether it is fast enough FOR ME | [DECISION-GUIDE](docs/DECISION-GUIDE.md) → the numbers in [BENCHMARKS](docs/BENCHMARKS.md) |
| operate a folder: inspect, back up, recover, poke around | [SHELL-GUIDE](docs/SHELL-GUIDE.md) · [AGENT-ACCESS-GUIDE](docs/AGENT-ACCESS-GUIDE.md) — the sidecar + the MCP + the gated writes · [EXPERIENCE-TOOLS](docs/EXPERIENCE-TOOLS.md) · [AGENTS-GUIDE §2](docs/AGENTS-GUIDE.md#2-the-tools-one-jar-the-subcommand-family-one-exit-contract) |
| read the raw folder, repair with the hands | [EXPERIENCE-DIRECT](docs/EXPERIENCE-DIRECT.md) |
| give AI agents a shared memory: the MCP tools, the seat topology, the lifecycle scripts | [AGENT-ACCESS-GUIDE](docs/AGENT-ACCESS-GUIDE.md) · the analysis doc: [MCP_DOCUMENTATION](docs/MCP_DOCUMENTATION.md) — the instruments, the advantages, the two-agent experiment, the run/stop scripts |
| drive it as an AI agent | [AGENTS-GUIDE](docs/AGENTS-GUIDE.md) |
| know what changed and what broke | [CHANGELOG](CHANGELOG.md) |
| run something end to end right now | [examples/quickstart](examples/quickstart/README.md) · the [agent lifecycle script](scripts/agent-lifecycle.sh) |
| see a worked application | [examples/task-manager](examples/task-manager/README.md) · [examples/task-board](examples/task-board/README.md) · [examples/solar-system](examples/solar-system) |

**The planning side:** the live roadmap is [MASTER-PLAN](docs/MASTER-PLAN.md); the per-task
filings live in [docs/tasks/](docs/tasks) (and in the task board). **The history
shelf:** [docs/history/](docs/history/) — the optimization programs, the write-path designs,
the reviews and the studies of the finished rounds, frozen with provenance.

## Contributing

Inbound contributions are licensed under the project's Apache-2.0 license (the
inbound=outbound default; no CLA). Pull requests welcome: keep the change
focused, add or pin a test for the behavior, and run `mvn clean test` before
opening. The DCO `Signed-off-by` line is appreciated but not required.
