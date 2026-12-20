# Embedding XdStorage — the contract

## Contents

- [Lifecycle](#lifecycle)
- [The exception-surface contract (EXSURF 78)](#the-exception-surface-contract-exsurf-78)
- [Transactions and threads](#transactions-and-threads)
- [JVM-wide static state (per-JVM, not per-storage)](#jvm-wide-static-state-per-jvm-not-per-storage)
- [Codegen requirements](#codegen-requirements)
- [Running on a JRE](#running-on-a-jre)
- [Files and durability](#files-and-durability)
- [Observability](#observability)
- [Configuration recap](#configuration-recap)
- [Compatibility & support statement](#compatibility--support-statement)
- [Tooling (2.2.0, the consolidated CLI)](#tooling-220-the-consolidated-cli)


Operational contract for applications embedding XdStorage 2.2.0. Everything here is behavior of the
current code, stated so embedding surprises are design-time, not production-time.

## Lifecycle

- **Open** via `XdStorageProvider.newOrGetFileStorage(name, folder[, format][, XdStorageConfig])`.
  The provider keeps a per-JVM registry keyed by **name**: a repeat call with the same name returns
  the *existing* instance and **ignores the folder argument** (a WARN is logged). Call `shutdown()`
  to unregister before reopening under changed parameters.
- **The folder is exclusively locked** (`.xdstorage.lock`, OS file lock + same-JVM registry) for the
  storage's lifetime. A second opener — another process or another instance in this JVM — gets
  `XdStorageFolderLock.XdStorageInUseException` (unchecked; the provider API predates the lock and
  cannot add a checked exception).
- **`shutdown()` is idempotent.** After it the *lifecycle* calls (`beginTransaction`/`commitTransaction`/
  `rollbackTransaction`/`shutdown`/`close`) throw
  `XdStorageRuntimeException("storage ... is shut down")`; the *operations* (`save`/`update`/`load`/`delete`
  and the reads) throw the checked `XdStorageException` with the same message — the exception-surface
  contract below.
  The shutdown first lets the WRITES in flight finish (commits, and the saves, updates and
  deletes staging their changes): it waits for them up to the default transaction timeout
  (15 s) before its checkpoint, so a commit that overlapped the shutdown is in the folder —
  and never half of it ([task 51](tasks/2.2.0/51-shutdown-checkpoint-commit-race.md)). An
  open but idle transaction is not waited for: it is refused when it next touches the
  storage. Quiesce your workers before shutting down all the same — a write still in flight
  when the wait runs out is cut the way a crash cuts it, and one WARN names the storage.
- **Threads:** a fixed pool (default 15) of non-daemon `xdstorage-worker-N` threads per storage.
  A forgotten `shutdown()` therefore blocks JVM exit. Options:
  `XdStorageConfig.builder().daemonWorkerThreads(true)` (workers can't block exit) and/or
  `.registerShutdownHook(true)` (best-effort close on JVM exit — does NOT substitute for daemon
  workers: hooks run only after the last non-daemon thread exits).
- **Timeouts are enforced lazily:** a timed-out transaction is actually rolled back when a lock wait,
  record latch, or the rollback-only sweeper trips — not by an independent expiry timer.


**The read-only MOUNT (MULTIREAD, 2.3.0/28).** A second process may open the same
folder WITHOUT the writer seat: `XdStorageConfig.builder().readOnlyMount(true).build()`
— no exclusive lock is taken, no open-time writes happen (the format marker, the
MODEL.yaml refresh and the stale-.tmp sweep are skipped), and every mutation refuses.
The mount serves the committed state **as of the mount** (the snapshot semantics — the
writer's later commits become visible at the next mount). The single-writer contract
stands untouched: the writer's seat is not taken, not shared, not weakened. When a
search query hits an index tree that needs maintenance (a torn tree, an enum tree laid
out by an older engine), the mount does NOT heal in place — the rebuild writes tree
files beside the writer, and the trees sit outside the atomic-write family. Instead it
answers by the **deferred scan** (2.3.0/31): the query is served from the
class data, the deferred plan is named in the log, and the heal belongs to the writer
at its next open. The broken data still refuses loudly — the defer covers the
maintenance need only. This is
what the agent surfaces (the sidecar/the MCP, read-only by default) sit on — see
[AGENT-ACCESS-GUIDE](AGENT-ACCESS-GUIDE.md).

## The exception-surface contract (EXSURF 78)

The library guarantees an unambiguous exception surface — the consumer's catch → rollback flow works
by contract, enforced at one boundary (the facade proxy installed at `XdStorageProvider`):

| Method family | The guaranteed type | Notes |
|---|---|---|
| `save` / `update` / `load` / `delete`, `has`, the search loads, `count` | **`XdStorageException`** (checked) | any internal failure (a raw runtime, the IO codec errors, the codegen at the first save, the closed-storage refusal) arrives wrapped cause-chained; the named subtypes (`XdStorageReferenceInvisibleException`, `XdStorageTrustBoundaryException`, `XdStorageWrapperGenerationException`, `XdStorageClasspathException` — 33 READERR: the declared class missing from the caller's classpath) pass through as-is — they ARE the bucket |
| `commitTransaction` / `rollbackTransaction` | **`XdStorageRuntimeException`** (unchecked) | the FK veto, the rollback-only commit refusal, the shutdown race refusals — always this type |
| `beginTransaction` / `shutdown` / `close` | **`XdStorageRuntimeException`** (unchecked) | the lifecycle: a consumer's `finally { rollback }`/shutdown never masks the original failure with a checked exception |
| `executeStructureUpdate`, `verify`, `backupTo` | **`XdStorageException`** (checked) | the same operation bucket |
| `explain` | **`XdStorageException`** (checked) | works without a transaction by design |
| Every collection-returning load/find | empty collection, **never `null`** | `load(Class, id)` returns null for a missing id — the documented single-object contract |

**The documented exceptions to the operation guarantee** (NOT reachable through the storage
operations, each its own named contract):
- `IllegalArgumentException` from the **`XdStorageConfig` builder** (the config validation, before
  any storage exists);
- `IllegalArgumentException` from the **`XdAgentJson`** parser/filler (the agent facade's malformed
  input);
- `IllegalStateException` from the **AOT pregeneration tool** (`XdStoragePreGeneratedWrappers` —
  the build-time manifest flow);
- the JVM `Error`s — never promised.

The enforcement is mechanical: `XdStorageExceptionSurfaceContractTest` pins the signatures, the
bucket hierarchy, the behavioral families (the null args, the closed storage, the FK veto, the trust
refusal), the empty collections and the catch → rollback flow.

## Transactions and threads

- **Transactions are bound to the owning thread** (`getCurrentTransaction()` by thread identity).
  Every CRUD call without an explicit transaction uses the current thread's binding and throws
  `"method must be executed in transaction"` when absent. The deliberate exception: `explain`
  works without a transaction **by design** (the plan is static index metadata — no snapshot
  needed; the internal probe transaction is rolled back immediately).
- **Thread pools inherit bindings:** a pool thread that abandons its transaction leaves it attached —
  the next task on that thread sees it as "current". Always commit/rollback in a `finally`, or pass
  transactions explicitly.
- **One transaction may be used from many threads** (parallel streams): the engine counts active
  threads per transaction and defers rollback until they all leave.
- A failed CRUD operation throws but does NOT auto-rollback the transaction; wrapper-generated
  accessors and search errors do mark it rollback-only. Commit of a rollback-only transaction throws —
  and the failure **tells you who poisoned the transaction**: the first mark records its cause
  (`transaction.getRollbackOnlyCause()` — the marking site, the root exception, the transaction's age
  at the mark, the cascade source), the commit failure names the site and chains the root exception as
  its cause, and repeat marks are counted on the record instead of overwriting it.
- **Concurrent writers are safe on the shared index trees (2.1.0):** B+tree key mutations
  stage into the writing transaction's overlay and apply at its commit, and the commit
  acquisition order is total — concurrent transactions queue instead of deadlocking on the
  class-level trees (the multi-writer rate is measured and stable — BENCHMARKS § the cost
  model;
  the 2.0.0-era behavior collapsed the same load through lock-timeout cycles).
- **Search fetches are READ COMMITTED over uncommitted foreign writes (2.2.0, documented):**
  a `find`/`count` over a search index evaluates the entries through the live search tree
  and serves each match's record — a record STAGED by another transaction can appear in
  the results (and the count) before its commit lands. The committed-state guarantee is
  exact after the writer settles (the commit or the rollback); for the strictly-committed
  accounting under concurrent writers, count after the writers settle or re-read the
  matched ids in a fresh transaction. This mirrors the engine's infrastructure READ
  COMMITTED posture (the search tree = the live structure, mutations in-place); the
  finding and the probe = [task 71](tasks/2.2.0/71-search-coverage.md). The user-facing
  search guide (the query semantics, the type × criteria matrix, the recipes):
  [SEARCH-GUIDE.md](SEARCH-GUIDE.md).
- **Conflicts are re-validated at commit time (2.1.0):** first-committer-wins covers the
  whole stage→commit window — if a foreign transaction committed a change to a record this
  transaction read, the loser's commit fails **loudly** (the conflict names the record) with
  the stored data intact; the retry pattern is a fresh read in a new transaction. Staged-but-
  aborted foreign work does not trigger false conflicts (the semantics are content-based).
- Nested transactions: `beginTransaction(parentTx, timeout)`; a nested rollback does not poison the
  parent (downward-only rollback-only cascade). **NOT RECOMMENDED for load-heavy use** — the
  status decision of 2026-10-26 stands until [task 12](tasks/2.2.0/12-nested-transactions-load-safety.md)
  is closed (lifted or deprecated); see the transaction-failure diagnostics for the failure
  families. Two rules a caller meets: a nested transaction is bound to the thread that began
  it, and a parent's commit does not wait out a nested transaction left running on ANOTHER
  thread — after 5 seconds that transaction is rolled back, and the parent with it (2.2.0; a
  nested transaction abandoned on its own thread, or past its timeout, is swept as before).
  The isolation stress test of the machinery (`XdStorageNestedTransactionIsolationStressTest`,
  8 workers with 100 ms budgets) runs in the default suite. Prefer flat transactions with
  explicit compensating code.
- **Abandoned top-level transactions are NOT force-swept at `beginTransaction`** (the
  ZOMBIELATCH decision, docs/tasks/2.1.0/36-zombie-latch-purge): a worker that swallows a
  failure without commit/rollback leaves its transaction latched until the lazy timeout
  enforcement trips — but the record latches are ADOPTABLE the moment the owner is
  dead (the R-27 latch skips for infrastructure + the dead-owner adoption make stale
  latches non-blocking for new work), the sweeper still rolls the zombie on contact,
  and a begin-time force-sweep would add cross-transaction interference to every
  `beginTransaction` on a reused pool thread for a hygiene bug the caller must fix
  (always terminate your transaction in a `finally`). The obligation is on the caller;
  the stress estates pin it (every worker `catch` ends its transaction).

## JVM-wide static state (per-JVM, not per-storage)

- `XdStorageProvider` registry (name → instance).
- Wrapper-codegen caches (`XdStorageClassMetadataRegistry`, proxy compilation engine): per-class
  metadata computed once, never evicted — warm them once, share across storages.
- **`COMMIT_SEQUENCE` is a single global counter** shared by all storages in the JVM — required for
  consistent cross-storage MVCC ordering.
- The deferred-id observer registry is JVM-global and keyed by class. **Not a leak since
  2.1.0 (task 46)**: the segments hold weak-reference values — a wrapper lives exactly as
  long as somebody holds it (its owning transaction); a registration whose id never lands
  and whose transaction completed is reclaimed by the GC, so the registry no longer
  survives `storage.shutdown()` with dead entries (the historical WeakHashMap leaked
  because its values strongly referenced their keys).
- The runtime-generated-class loader is a static `URLClassLoader` over `./gencode` — **created
  relative to the process working directory when the first wrapper is compiled at runtime, and
  pinned for the JVM's life**; it is never created when the wrappers were generated at build
  time (§ Running on a JRE). App-server redeploys that expect classloader isolation do not work
  with runtime-generated wrappers; build-time wrappers are ordinary classes of the
  application's own loader and are reloaded with it.

## Codegen requirements

Every entity class gets a generated **wrapper** — the subclass that gives it transactional
access, lazy loading and a working `equals`/`hashCode`. The engine cannot work without one, and
takes it from the first of these paths that delivers it:

1. **Build-time wrappers** (since 2.2.0) — generated while the application is built into its
   own classes, found through `META-INF/xdstorage/aot-wrappers.properties`. No compiler and no
   directory to write: the application runs on a **JRE** and from a **read-only working
   directory** (§ Running on a JRE).
2. **Runtime generation** — the system Java compiler of a **JDK**, when a wrapper is first
   needed, into `./gencode/` under the process working directory, which must be **writable**.
   (In the quickstart that is the first *load* — the first save compiles nothing; BENCHMARKS
   § Cold start.)
3. **Neither**: opening a storage fails with `XdStorageRuntimeException` naming the cause and
   the fix — before the storage folder is locked or touched. Nothing degrades silently: until
   2.2.0 a JRE or a read-only working directory went on with *dummy* wrappers behind one ERROR
   line (broken `equals`/`hashCode`).

A build-time wrapper is accepted only if it was generated for the class **as it is loaded
now**: the generator records a fingerprint of the class and the engine version next to every
wrapper, and the engine checks it when it takes the wrapper. One that does not match is
*stale* — the class or the engine changed after the last build. On a JDK the engine compiles a
fresh wrapper and logs one WARN; on a JRE the first use of the class fails with the same
exception, naming the stale wrapper. Either way: **rebuild the application**.

What the entity classes themselves must satisfy is unchanged:

- Every persisted field follows **JavaBeans**: a getter AND a setter. A field that has a
  getter but no setter (a common slip on generated/Lombok-annotated collections) is **dropped
  from persistence with a WARN** — it is never written and never restored; nothing round-trips.
  The engine logs the drop once per class at metadata load; check the WARN before assuming a
  collection "did not save".
- Entity classes must be **top-level** (nested classes cannot be compiled on JDK 9+).

## Running on a JRE

> **THE TOOLS JAR (2.3.0) SHIPS THE WRAPPERS AUTOMATICALLY**: the tools build runs
> GenerateWrappers at `prepare-package` — the entity classes bundled into the jar
> (the KB model, the legacy entities) carry their wrappers INSIDE the artifact; the
> bare-JRE runtime needs nothing extra. For YOUR OWN application's classes see the
> Maven plugin / the manual command below (the build needs a JDK — the artifact does not).

Since 2.2.0 ([task 2.2.0/08](tasks/2.2.0/08-fp3-jre-aot.md)). Three steps: generate the wrappers
when the application is built, ship a runtime without the compiler, run.
**Verified on the 2.3.0 tree** ([2.3.0/66](tasks/2.3.0/66-jre-consumer-verification.md)):
`run-on-jre.sh` built the quickstart with this plugin (42 wrappers inside the application jar),
made a 65 MB jlink image without `jdk.compiler`, and ran the demo `QUICKSTART-OK` from a
read-only working directory and from a sandbox with a fully read-only root — no `./gencode`
anywhere, nothing compiled at runtime. The tools jar carries the same guarantee through CI
(the `bare-jre` workflow: a real Adoptium JRE, `javac` asserted absent, a full write→read→FTS
cycle). The quickstart does
all three without Docker in
[`examples/quickstart/run-on-jre.sh`](../examples/quickstart/run-on-jre.sh) — the demo runs from
a read-only working directory, and inside a sandbox whose whole root filesystem is read-only —
and packages the same steps in its `Dockerfile`. The read-only part of that proof runs on
Linux only: Windows cannot make a directory read-only through the JDK (`File.setWritable(false)`
returns `false` for a directory, and the attribute would not stop a child from being created
there), so the Windows CI leg skips the two tests of the read-only working directory and
reports them skipped ([task 2.2.0/08](tasks/2.2.0/08-fp3-jre-aot.md), Not done).

### 1. Generate the wrappers at build time — Maven

```xml
<plugin>
    <groupId>io.github.xdstorage</groupId>
    <artifactId>xdstorage-codegen-maven-plugin</artifactId>
    <version>2.3.0</version>                 <!-- always the engine's version -->
    <executions>
        <execution>
            <goals>
                <goal>generate-wrappers</goal> <!-- bound to the process-classes phase -->
            </goals>
        </execution>
    </executions>
</plugin>
```

The goal scans the application's classes **and its whole compile classpath** — the engine's own
classes are entities too — and writes three wrapper classes per entity plus the manifest into
`target/classes`, so they end up inside the application jar. It uses the generator of the
engine version the application depends on (the plugin carries no engine of its own).

| Parameter | Property | Default | Meaning |
|---|---|---|---|
| `classesDirectory` | — | `${project.build.outputDirectory}` | scanned; where the wrappers and the manifest go |
| `additionalRoots` | — | — | more directories and jars to scan for entity classes |
| `release` | `xdstorage.codegen.release` | `maven.compiler.release`, else `8` | the Java release the wrappers are compiled for |
| `skip` | `xdstorage.codegen.skip` | `false` | skip the generation |

**License note (the generated output):** the wrapper classes the plugin writes
belong to the consumer's build; the Apache-2.0 license on the generator imposes
no obligations on the generated output (the common Apache-ecosystem position —
also stated in NOTICE).

A wrapper compiled for 8 runs on every later Java. The goal is incremental: a wrapper whose
class and engine version are unchanged is not written again (≈ 0.17 s against ≈ 0.7 s cold for
the quickstart — BENCHMARKS § Cold start).

The plugin is published under the engine's version (2.2.0 is on Maven Central; 2.3.0 rides the
2.3.0 release). Until a release carries it, build it from the repository: `mvn install
-DskipTests` in the root, then `mvn -f tools/xdstorage-codegen-maven-plugin/pom.xml install`.

### Other build tools — the command line

```bash
java -jar xdstorage-tools-2.2.0.jar generate-wrappers \
     --release 8 --output <classes directory> <classes directory> <the engine's jar and every jar that holds entities>
```

In Gradle, a `JavaExec` task after `classes` with `classpath = sourceSets.main.runtimeClasspath`
and those arguments (`sourceSets.main.output.classesDirs` + the runtime classpath entries as the
roots). Exit status 1 is a usage error, 2 a failed generation; the stdout line carries the
counts.

### 2. A runtime without the compiler

A jlink image of the modules the engine and its dependencies need at runtime (the list
`run-on-jre.sh` links):

```
jlink --add-modules java.base,java.logging,java.management,java.naming,java.transaction.xa,java.xml,java.sql,jdk.unsupported \
      --strip-debug --no-header-files --no-man-pages --output target/jre
```

Add whatever your own dependencies need (a logging backend may ask for more modules). A vendor
JRE works the same — any runtime in which `jdk.compiler` is absent. Verified on a jlink image
of OpenJDK 21; the bytecode is `release=8`.

### 3. Run

`java -cp <application jar:dependencies> …` — nothing special about it. The working directory
may be read-only; the storage folder must be writable, as always.

### What you will see when a wrapper is missing

| Situation | On a JDK | On a JRE |
|---|---|---|
| no wrapper for the class | compiled when first needed (in the quickstart: at the first load), into `./gencode` | **the open fails**: "… no pre-generated wrapper is on the classpath and this runtime has no Java compiler … Fix: generate the wrappers at build time with the xdstorage-codegen Maven plugin (docs/EMBEDDING.md, Running on a JRE), or run on a JDK." |
| the wrapper is stale | one WARN, compiled when first needed | **the first use of the class fails**: "… it is STALE — generated for fingerprint …, the class as loaded has … Fix: rebuild the application to refresh the wrappers (a clean build), or run on a JDK." |
| `./gencode` cannot be created | **the open fails**: "… the working directory is not writable. Fix: generate the wrappers at build time …, or start the application from a writable working directory." | never reached — no directory is needed |

The exception is the cause of the engine's regular `XdStorageRuntimeException`; its message is
repeated on the outermost line, where a log shows it.

## Files and durability

> **⚠️ THE DURABILITY CONTRACT — READ BEFORE TRUSTING «DURABLE»:** by default
> (`durableWrites=false`) commits are **PROCESS-CRASH-SAFE ONLY** — the OS page
> cache survives the process kill, but **a POWER LOSS / kernel panic loses the
> recent commits** (the journals are in the same page cache — they do NOT protect
> against the power loss). The power-loss safety = strictly opt-in:
> `durableWrites(true)` = the fsync per written file (the cost is a large measured multiple —
> DECISION-GUIDE § where it loses; the fsync binds
> canonical shape). The fast-durable design round = docs/tasks/2.3.0/54-fastdurable.md
> (the single journal-barrier strategy — the target ≤ 2–3× OFF).

- The storage folder is engine-owned: `structure/*.yaml`, `data/<Class>/*.yaml` (YAML default),
  `indexes/<Class>/<Class>.yaml` (id-index / B+Tree heads and nodes — see the layout migration,
  docs/tasks/2.1.0/51, EMBEDDING § Upgrade from 2.0.0 below);
  **all commit journals live under `data/<Class>/journal/`** — including the id-index and
  search-key journals (task 54 JRNLDATA: the index journals are DATA CARRIERS — the sole
  durable location of the un-checkpointed id→fragment addressability between checkpoints —
  and live with the data they protect, not inside the derived-index directory)
  plus `.xdstorage.lock`, the format marker `.xdstorage.meta`, and — the marker ON by
  default (COMMITMARK, [50](tasks/2.2.0/50-commit-marker-cross-resource-atomicity.md)) — the
  cross-resource commit journal `tx-commit.yaml` at the folder root (one append-only record
  per commit: the transaction's single point of no return).
  Do not edit files while the storage is open.
- On open, legacy `data/XdStorageBTree/` and `data/XdStorageBTreeNode/` directories are
  **moved** into `indexes/` (one-time, loud INFO); new storages create the layout directly. This
  is a **layout discovery** — not a format break — the format version stays the same.
- Default write-out is process-crash-safe (atomic rename), NOT power-loss-safe. Enable
  `XdStorageConfig.builder().durableWrites(true)` for fsync-per-commit power-loss safety.
  Two flags govern the durability shape: `atomicCommits` (default on) turns the
  transaction-coordinator journal on/off; `durableWrites` (default off) turns the
  commit-point fsync on/off — together they pick the crash tier
  (see docs/analysis/TX-JOURNAL-DESIGN.md).
- **Cross-resource commit atomicity** ([50](tasks/2.2.0/50-commit-marker-cross-resource-atomicity.md)):
  one commit is appended to several journals in a row — the data journal and the id-index journal
  of every class it touches. With `atomicCommits(false)` a crash WHILE a commit
  is in flight can leave the transaction half applied — the hole is pinned by
  `XdStorageCrashAtomicityCharacterizationTest`. With `atomicCommits(true)` every batch is
  appended <em>prepared</em>, and ONE record is then appended to `tx-commit.yaml` — the commit
  point, fsynced under `durableWrites` before the commit returns (the default since the
  option-B soak — the disclosed flip; the worst arm measured −2.2%). Recovery applies a prepared
  batch only when its transaction is in the commit journal: a crash at ANY seam leaves the
  transaction wholly present or wholly absent (pinned by `XdStorageCommitMarkerAtomicityTest`,
  including a REAL process kill at a between-appends seam). A folder written with the marker and
  read by an older library (or with the flag off) replays the prepared batches as committed —
  the pre-marker behavior, no worse. The commit journal compacts at open: entries below the
  lowest serial still held by any resource journal are dropped (a journal without trailers
  postpones the compaction); `backupTo` copies it; `verify()` reports it as
  `commit-journal`.
- **The transaction journal v2 — the coordinator state machine** ([19](tasks/2.3.0/19-txjournal-protocol.md)):
  alongside the v1 commit marker, every commit appends its state machine to `journal/tx-journal-v2.log`:
  `BEGIN` → one `ENTRY` per touched resource (the reference; the per-resource journals keep the
  detail) → `EOF` → `COMMITTED` — the COMMITTED fsynced (durableWrites mode) right after the
  phase-1 journal flush, so the base mutations stream ONLY under the committed state. The recovery
  is therefore REDO-only: a committed-but-interrupted transaction is finished by the idempotent
  re-apply (the put-by-id last-wins, the delete absent-ok, the id counters fold as high-water
  marks); a pre-commit crash is the clean discard of the tail (no undo records, no before-images
  exist). The interleaved transactions classify per-tx (every record carries the tx id). The
  checkpoint fold drops only the records below the last COMMITTED — a committing tail always
  survives the fold. The v2 journal's presence is the era discriminator: a folder without it
  replays the legacy v1 way unchanged. Pinned by the crash-window matrix
  (`XdStorageCrashWindowMatrixTest` — W1/W2 discard, W3 redo, W4 folded), the interleaved-tx
  recovery, the fold bound, and the legacy replay.
- **A commit journal damaged in its middle is refused, not skipped** (WAL, docs/tasks/2.2.0/06).
  A truncated tail — a crash mid-append — is discarded as before, and the warning names the
  exact commit serials lost. But a record that cannot be parsed while further complete batches
  follow it in the same file is damage: the storage refuses to open that resource with
  `… is CORRUPT in batch N …`, instead of silently dropping every later commit in the journal.
  **36 MCPWRITE (2.3.0) supersedes the blanket refuse with the self-recovery:** the damaged
  batch is SKIPPED WHOLE with the WARN naming the loss, the tokenizer resyncs past its
  sentinel, and the later batches replay; when the skipped damage is followed by a forward
  serial (the genuine middle corruption) or the stack does not resolve, the journal SELF-HEALS
  by the descending sentinel-prefix scan — the file is truncated to the last clean prefix and
  rewritten, so the next open is clean. The recovery of the incident's manual surgery,
  automated.
  (the behavior before 2.2.0). Restore the folder from a backup, or rebuild the journal from
  the base file knowingly.
- Resource files carry an EOF sentinel; a truncated file fails loudly at open. Pre-sentinel legacy
  storages: open once with `acceptMissingEofSentinel(true)` and let the first commit rewrite the files.
- Stale `*.tmp` files from a previous crash are swept at open.
- **The infra-record visibility wait (VISBUDGET, 2.2.0/31)**: a reader that meets another
  transaction's invisibly-committed infra record (the lazy tree heads) waits on the
  RECORD's monitor — the owner's commit or rollback wakes it immediately (the
  notification); the timed slice = the owner-crash fallback only. The budget bounds the
  fallback: `visibilityWaitBudgetMs` (0 = the caller's transaction timeout, the default).
  The poll-spin is gone — the wake is event-driven.
- **Trust boundary:** the files carry class names the engine instantiates — open only a folder
  your application wrote, or one whose author you trust. The XML reader processes no DTD: a
  `<!DOCTYPE>` in an XML-format folder is refused loudly (the external-entity hardening,
  docs/tasks/2.2.0/36); what a foreign folder may do is designed in docs/tasks/2.2.0/37.
  The model after the 2.2.0/61 hardening (the gate covers the containers, the enums, the
  array components and the typed item tokens — not only the record roots):
  - **The STRONG tier (the exact FQCNs, the app's own voice):** the classes you NAME
    through the public API plus their embedded closures (the collections, the maps, the
    arrays, the value objects, the enums — walked from the application's own metadata,
    never from a data file), and the classes registered explicitly via
    `XdStorageConfig.builder().trustedClasses(...)` (the runtime subtypes behind an
    `Object`/interface/abstract-declared field live in no closure — the registration is
    their designed path).
  - **The CLAIM tier (the folder-supplied names):** the `data/<Class>/` directory names
    and the structure stems corroborate a spelling only when the JVM side walked the
    class — a forged empty directory whitelists nothing, and a JDK class name can never
    be corroborated.
  - **The range reads scale**: the range walk positions from the FIRST leaf (the
    key-comparison pass over the pre-fromKey keys = cheap per key; negligible below
    ~100k keys per index). The descent-based positioning (O(log) landing) = the
    2.3.0 improvement (task 39; the implementation proven, the defer per the
    maintainer's budget).
  - **The JDK containers by TYPE:** every `Collection`/`Map` the JDK ships reads in every
    format (the 12-name vocabulary is gone — `Collections$SingletonList` behaves
    identically in YAML and XML); the JDK non-containers stay gated.
  - **The defense in depth:** a parsed record whose class is not its resource's entity
    class refuses loudly (never a cache-poisoning null key); the refusal rides as the
    typed `XdStorageTrustBoundaryException` (the unmasked posture, PR 135).

- **The YAML emitter indent cache (WRITEATTR, 2.2.0/64)**: the emitter's per-level
  indent strings are cached (the lazy-growing list) — one append per line instead of
  the per-level loop (the write-path profile: the indent loop = 11.2% of the
  cascadeSave CPU; the cache = +58% on the scan-bound cascade shape). The golden
  write fixtures byte-stable.
- **The search-index journal** (2.2.0/48, the flag `searchIndexJournalWrites`, default
  off) honors `durableWrites` the same way: with both flags on, every search-index
  journal append fsyncs before the commit returns (the measured price ≈ 5.5 ms per
  append). Without `durableWrites` the journal is OS-cache best-effort: a process kill
  keeps the appended bytes; a power loss may lose the un-fsynced tail. The search trees
  are derivable from the data records (the rebuild path), so a journal loss is never
  data loss — the journal is an accelerator over a derivable structure. The search
  recipes (the index lifecycle, the torn-tree self-heal, the query semantics):
  [SEARCH-GUIDE.md](SEARCH-GUIDE.md).

### Cascade save, foreign keys, and transactions

`@XdStorageAutoSave` on a parent's child field cascades an upsert of the annotated children
(collections, single references, arrays, and MAP values that carry an id-field) inside the
parent's save/update call — same transaction, same 2PC atomicity, child triggers and
observers fire as for explicit saves, and a failed cascade aborts the save. Removed children
are NOT deleted; re-save re-upserts every annotated child. Full contract:
GUIDE (docs/GUIDE.md) § Cascade save; executable proof: `XdStorageAutoSaveCascadeTest`.

**The machine-object boundary** (`@XdStorageMachineObject`, docs/tasks/2.3.0/53): a class
marked with it is the engine-internal MACHINERY, not the user graph. The cascade does not
descend from it (its own `@XdStorageAutoSave` fields are never walked) nor into it (a
machine child is neither upserted nor descended — its lifecycle = the explicit saves), and
the FK engine registers none of its relations and skips its objects (no FK pairs, no FK
B-trees; the skip logs one WARN). Mark the classes the engine itself persists and updates
as internal machinery (the FTS root catalogue carries the flag); a user graph referencing
a machine object is unaffected — the machine field behaves as a plain serialized field
(the id-reference in the parent's record, the full record loads by its own id). Motivation:
the measured per-node cascade+FK-diff non-linearity on the engine-objects graphs (52 min of
CPU in the FK overlay on one FTS import). Executable proof: `XdStorageMachineObjectPinTest`.

**The foreign-key operational contract** (the pair `@XdStorageAutoSave` + `@XdStorageParentObject`):

- Each relation is TWO persistent B+trees — the **front** tree (parent id → child ids) and the
  **reverse** tree (child id → parent id) — created at first save and maintained automatically
  in the SAME transaction as the data write; the application never touches them. They double
  as the navigation index: "load the children of P" / "load the parent of C" answer from the
  trees without a data scan (measured free, ~1.0× — BENCHMARKS § FK A/B).
- A child participates in the relation only when its back-reference carries
  `@XdStorageParentObject`; without the marker the relation does not exist for the FK engine.
- Deletion ordering: children first, the parent after — a secondary-key entry is removed with
  the child's deletion, in the same transaction.
- **The three vetoes are commit-time hard failures** (the commit rolls back, no partial state):
  a duplicate (parent, child) pair; deleting a child whose parent still references it;
  deleting a parent that still has live children. Design your delete cycle accordingly:
  remove the child from the parent's collection, update the parent, then delete the child.
- Id timing is engine-handled: auto-generated (deferred) child ids wait via the deferred-id
  waiters; manual-id parents are validated at commit.
- `enableForeignKeys=false` skips the trees and the vetoes (the cascade still runs). Embedded
  children (`StoreWithParentObject`) bypass FK validation by design. In-transaction reads see
  the transaction's own secondary-key changes before commit (read-your-own-read; the trees are
  per-transaction staged).
- **The cost is real and measured**: the FK writes cost above FK-off but FLAT in the tree
  size since the task-21 keyed descent (the linear O(relations) scan is gone — 160.3× →
  19.7× at 100k relations, 8× faster): the head-to-head fresh pair v2.1.5 → 2.2.0
  (the same JMH instrument, docs/perf/bench-220-h2h-2026-12/): cascade-save **×2.2–2.5**,
  child delete **×1.2–1.3**, parent update **×1.2–1.4** (the historical
  19.7–24.2× / 12.4–19.1× / 1.25–1.35× rows = the older-era claims — see
  BENCHMARKS-HISTORY); FK reads are free. Enable
  FK for integrity-critical graphs, not hot write loops (BENCHMARKS § FK A/B — the
  post-fix set; GUIDE § Foreign keys for the full rules).
- **The other child-index family — searching parents THROUGH their children** (the child
  search join: `childrenIndexes` + `XdStorageChildCriterion`) is a different machinery with
  its own semantics; the disambiguation (the navigation trees vs the search join, when to
  use which) and the full contract: [SEARCH-GUIDE.md](SEARCH-GUIDE.md) § Searching through
  children.

### After a power loss

The default configuration is **process-crash safe (atomic rename), not power-loss safe** —
power loss additionally loses the OS page cache, so a "successfully written" file can come
back with its tail missing. The verified behavior matrix
(`XdStoragePowerLossRecoveryMatrixTest` — simulated by truncation, every cell pinned):

| Damage (simulated) | Outcome with defaults | Recovery |
|---|---|---|
| commit journal tail torn | **opens clean** (lost-tail WARN; records after the cut discarded by design) | none — recent commits since the cut are lost |
| commit journal (`tx-commit.yaml`) tail torn | **opens clean** (the last unterminated commit block is discarded with a WARN — the transaction it named never reached its point of no return; its prepared batches are skipped) | none — that transaction is lost whole, not half applied |
| the ID-INDEX base (`indexes/<Class>/index.yaml`) torn | **opens REPAIRED** (2.2.0/55): the intact index journal replays; the emptied journal → the index REBUILDS from the data fragments (durable; a class with no records rebuilds to the healthy empty index) | none — self-service; the manual repair is gone |
| an enum search index laid out by a PRE-2.2.0-RC engine (the keys in the enum's declaration order — TME9's old-folder caveat) | **opens with a loud WARNING and heals at the first find** (2.3.0/08): the detector (once per session per enum index, at the tree's first load) walks the leaf chain against the serving comparator — the misorder betrays itself inside every leaf — warns, and the FIRST `find()` through the index rebuilds it from the records in place (the 62 machinery: the ids/timestamps intact, durable across the reopen). The writes to the unreachable records refuse (the app's guidance) until a status search heals the folder; the union/IN paths serve throughout | the MANDATORY upgrade step for every enum-indexed folder of the pre-fix era: the first search through each enum index heals it — or re-populate (the recipe); docs/tasks/2.3.0/08 |
| a SEARCH tree torn (the two tree-header files per index; the node files can only be littered by hand — the atomic write covers the real power loss) | **opens REPAIRED** (2.2.0/62): the first `find()` detects the torn-IO family and REBUILDS the pair from the data fragments — walk-first (a destroyed data side still refuses loudly), the pair rule (either tree torn = both reset), durable across the reopen; the search journal replay stays idempotent over the rebuilt entries. The five-typed upgrade state (the CCE family) is NOT this trigger — that row's manual recipe stands | none — self-service for the torn-IO shape; the old node files of the torn trees are unreferenced litter (the future sweep story) |
| structure files/journals torn | opens clean (the same lost-tail semantics) | none |
| redundant copies (the search tree holds entity copies) | a torn data journal is masked — reads keep working | none (do not rely on this: it is redundancy, not a guarantee) |

**What is lost:** everything since the last durable point — with `durableWrites=false`
(the default) that is unbounded (the OS page cache is lost with the power); with
`durableWrites=true` (fsync per commit; the measured cost multiple — DECISION-GUIDE § where
it loses —
BENCHMARKS § Canonical) the loss shrinks to nothing.

**Cleanup after a crash (the recovery-purge recipe).** A torn multi-file commit can leave
residue: a persisted collection referencing a record whose insert never became durable,
and foreign-key pairs whose record is gone. Reading such a collection throws
`cannot load by reference` (loud, by design) and marks the reading transaction
rollback-only — so a recovery purge must NOT run in one shared transaction. The recipe
(see `XdStorageCrashAndPurgeStressTest` for the full implementation):

1. **One transaction per subtree** (per parent and its children) — a poisoned
   (rollback-only) transaction is rolled back and the purge continues with a fresh one;
   per-element `catch` in a shared transaction cannot survive a rollback-only mark.
2. **Children-first order**, failures counted and skipped — a skipped subtree is retried
   in the next pass; repeat until no progress is made.
3. **Root-down scorched earth** as the last pass: load every record of each class
   (children first) and delete, tolerating per-record failures.
4. **Drop the FK indexes of the purged classes before the by-class pass.** The by-class
   pass deletes children and parents in separate transactions, so a foreign-key
   expectation armed in the children's transaction would veto at its own commit before
   the parents' transaction dissolves the pairs. The records are being deleted anyway —
   drop the FK tree files of the purged classes (both directions) and reopen: the purge
   then runs without FK enforcement, exactly like disabling constraints for a recovery
   purge in a conventional database.
5. **A class whose index tree the crash broke** (repeated "node referenced but
   missing" on every access) cannot route deletes at all: drop that class's data
   directory AND its tree structure files, reopen — the class is being purged anyway,
   so dropping its store IS the cleanup.
6. **Verify**: per-class emptiness checks always execute; embedded children
   (`StoreWithParentObject`) are counted by their record FILES on disk (the facade
   cannot load embedded classes — the disk is the witness).

**The recipe:** (0) run `XdStorageProvider.verify(folder)` — the read-only integrity walk
(VERIFY, docs/tasks/2.1.0/26) that mechanizes these checks: per-file sentinel state
(`TRUNCATED` names the file), journal state and record counts (torn tails named), data
objects vs id-index entries per class, the format marker, orphaned journals, stale `.tmp`
litter, and a live folder lock (reported as IN USE, never refused). The verdict: `OK` —
nothing to act on; `WARNINGS` — damage the engine tolerates by design (torn journal tails,
base-less journals, litter, legacy v1 files); `CORRUPT` — a v2 file without its sentinel,
an unparseable file, a count mismatch. (1) reopen normally — most damage opens clean or
fails loudly; (2) on a loud
`TRUNCATED` sentinel failure, reopen once with `acceptMissingEofSentinel(true)` — the storage
opens with the readable prefix and rewrites files on the next commit (expect partial content:
verify critical objects); (3) if the lost tail is unacceptable, restore from backup
(§ Backup and restore) instead of accepting the truncation.

**The `durableWrites` default is OFF by explicit decision** (2.1.0 re-decision, docs/tasks/
2.1.0/23): the fsync write cost (a large measured multiple on the
canonical 2026-11-21 baseline — the non-fsync path got 24× faster since) would falsify the
published throughput envelope, and the matrix shows the default path never opens silently-partial.
Flip `XdStorageConfig.builder().durableWrites(true)` when power-loss durability matters more than
write throughput — that is exactly the incident class the flag exists for.

### Backup and restore

The tested operability contract: **close the storage (`shutdown()`), copy the folder with
plain file operations, open the copy** under a new storage name. Every read answers from the
copy: object counts, load-by-id, indexed EQUALS and range queries across all storage policies
(the executable proof: `XdStorageBackupRestoreWalkthroughTest` in the reliability suite).

- **A copy made by hand stands on its own (2.2.0, PORTREL).** The recorded resource ids are
  STORAGE-RELATIVE (`data/<Class>/…`) and resolve against the folder actually opened — so a
  plain `cp -r` of a CLOSED folder restores anywhere: the same path, another path, another
  machine, a container volume to a host directory. A copy can no longer redirect its reads
  or writes into the original (the two-writers hazard is gone by construction). Folders
  written by 2.1.x and earlier recorded the open-time spelling verbatim (an absolute path,
  or a CWD-anchored relative one); 2.2.0 reads those through the same tail cut — the copy
  resolves into its OWN files, never the original's — and migrates each value to the
  storage-relative form on that record's next write; `verify()` names the unmigrated ones
  as `RECORDED PREFIX` warnings until then. (The relocation pins:
  `XdStorageRecordedPathsContractTest` + `XdStoragePortrelCompatMatrixTest`.)
- The `.xdstorage.lock` FILE travels with the backup and is harmless — a clean `shutdown()`
  releases the OS file lock; the copy re-acquires its own. (A stale lock file from an unclean
  shutdown is equally harmless — also pinned by the test.) What must NOT be copied is an
  **open** folder: a copied-while-open folder has no defined content state, and on Windows
  the copy does not even complete — the lock on `.xdstorage.lock` is mandatory there, and no
  other handle reads that file until the storage is closed. On Linux and macOS the lock is
  advisory and such a copy succeeds, which makes the undefined state easier to miss.
- No export/import step, no format conversion — the copy IS a restorable backup. For
  scheduled backups: close (or snapshot from a second machine while the first is closed),
  `cp -r`, reopen.

- **Programmatic backup** (FP-5, 2.2.0, docs/tasks/2.2.0/15):
  `IXdFileStorage.backupTo(Path)` — a copy that stands on its own and holds what was committed
  when it was taken.

  ```java
  storage.backupTo(Paths.get("/data/backups/snapshot-2026-11-27"));   // closes `storage`
  XdStorageProvider.verify(Paths.get("/data/backups/snapshot-2026-11-27"));  // OK
  IXdFileStorage copy = XdStorageProvider.newOrGetFileStorage("snapshot",
          "/data/backups/snapshot-2026-11-27", 128);
  IXdFileStorage live = XdStorageProvider.newOrGetFileStorage("live", "/data/live-db", 128);  // keep working
  ```

  **The contract.** The call closes the source — its shutdown checkpoint puts every committed
  change into the base files — then copies the folder, without the lock file. A 2.2.0-format
  folder needs no rewriting (its recorded ids are storage-relative and resolve wherever the
  copy stands); a folder written by an earlier version gets its recorded prefixes rewritten
  to the copy's own location, so its legacy values do not name the original. So the copy
  answers the same
  queries whether or not the original exists, and passes `XdStorageProvider.verify`. Reopen
  the source to keep working. The destination must be a new or an empty directory outside the
  storage folder; one the call created is removed again if the copy fails. A write in flight
  when the call lands finishes first — the shutdown waits for it — so the copy holds every
  transaction that committed before the call returned. Only a write still in flight when
  that wait runs out (the default transaction timeout) is cut the way a crash cuts it, with
  the same limits for a commit spanning several classes.

  The executable proofs: `XdStorageBackupToTest` (every policy and index kind answered from
  the copy with the source moved away; a relative source folder; the refusals),
  `XdStorageBackupUnderLoadStressTest` (the copy taken while four threads commit — every
  pair committed before the call returned is in the copy, no transaction is cut in half)
  and `XdStorageShutdownCheckpointRaceTest` (a commit parked between its phases against
  `checkpoint()` and against `shutdown()`). Out of scope: incremental or scheduled backups, compression,
  encryption.

- `verify(folder)` (task 26) is the acceptance instrument — run it against every produced
  backup folder before trusting its content.

## Observability

- Logging: the library logs through **SLF4J** (`org.slf4j.Logger`). The jar ships **no logging
  backend and no logging configuration** — the backend and its configuration are the
  application's choice: logback, log4j2 via `log4j-slf4j2-impl`, `slf4j-jdk14`, or none (a
  backend-less application sees at most SLF4J's single documented "no provider" notice, never
  engine output). Level discipline: INFO is reserved for rare lifecycle events (storage
  open/shutdown, journal checkpoint); the per-operation trace is DEBUG. Ready-made quiet and
  diagnostic configurations (log4j2 + logback) live in
  [docs/examples/logging/](examples/logging/README.md).
- Metrics: `storage.getMetrics()` — per-storage counters (transactions begun/committed/rolled back,
  rollback-only marks, timeout sweeps, resource write-outs with nanos, active gauge). JVM-wide
  anomaly counters (lock-acquisition timeouts, 1s+ lock waits, find-retry budget exhaustions):
  `XdStorageMetrics.engineEvents()`. JMX/Micrometer export is left to the embedder — read the
  snapshot periodically.

## Configuration recap

`XdStorageConfig` (the defaults; the measured trade-offs live in BENCHMARKS):

| Setting | Default | What it does |
|---|---|---|
| `enableForeignKeys` | `true` | relations to independent-policy children (`@XdStorageAutoSave` + `@XdStorageParentObject`) get persistent front/reverse B+tree indexes; deleting a still-referenced child fails loudly |
| `indexJournalWrites` | `true` | hash id-index commits journaled: O(delta) appends instead of the O(N) rewrite; a clean shutdown checkpoints every journal |
| `journalWrites` | `true` | data-class commits journaled; `false` = the classic full-file rewrite |
| `journalCheckpointBytes` | `16MB` | the journal checkpoint threshold |
| `durableWrites` | `false` | the fsync per written file (power-loss safety); off = process-crash-safe only — see § Durability |
| `acceptMissingEofSentinel` | `false` | the lenient open for the legacy (pre-sentinel) folders |
| `txMaterializedObjectsCap` | `0` (unlimited) | the per-transaction materialization cap |
| `daemonWorkerThreads` | `false` | the daemon flag on the worker threads |
| `registerShutdownHook` | `false` | the JVM shutdown hook registration |
| `workerPoolSize` | `15` | the worker pool size |
| `defaultTransactionTimeoutMillis` | `15000` | the default transaction timeout |
| `isolationLevel` | `SNAPSHOT` | the isolation level |
| `atomicCommits` | `true` | the cross-resource commit marker: one durable point of no return per commit |
| `cacheRecordsCap` | `0` (unlimited) | the record-cache eviction cap per data resource. Keep 0 unless the heap is the constraint: the measured trade at N=50k — the cap=10k saves heap ×2.4 but costs the scans ×10–20 and the updates ×13.7 (the capped cache oscillates reload/evict around the scan-driven materializations). For the large-DB/small-heap deployments only. Numbers: [BENCHMARKS § the cache cap](BENCHMARKS.md) |
Journal files live in the `journal` SUBDIRECTORY of their resource's directory
(`data/<Class>/journal/<base>-journal.yaml`, e.g. `data/Order/journal/Order-1-journal.yaml`,
`data/Order/journal/index-journal.yaml`, `structure/journal/...`) — a class folder holds only
bases. JRNLNAME (2.1): the journal name is a SUFFIX on the extension-less base — never a stacked
extension. Older namings are read-compatible and migrate automatically at the file's next replay:
the 2.0.0-era stacked name (`Order-1.yaml.journal.yaml`) and the pre-subdirectory sibling name
(`Order-1-journal.yaml` next to the base); when several namings are present the journal-directory
file wins and the superseded twins are removed (WARN). A journal of a resource the session never
touches keeps its old name (its appends land inside it, nothing is lost) until that resource's
next prepare.

- `visibilityWaitBudgetMs` (VISBUDGET 31, default 0 = the caller's transaction timeout): the infra-record visibility wait budget — the wait = the commit notification, the budget bounds the owner-crash fallback only.

## Compatibility & support statement

E-6: what "supported" means, stated up front so upgrades are design-time decisions.

### JDK matrix

| Artifact | Requirement |
|---|---|
| Library bytecode | Java **8** (`release=8`, platform API pinned — H-5) |
| Runtime | any JRE/JDK 8+ **for the bytecode**. A **JDK** when the engine generates the wrappers itself (§ Codegen requirements); with build-time wrappers a **JRE** is enough (§ Running on a JRE — verified on a jlink image of OpenJDK 21) |
| Building XdStorage itself | JDK **17+**, Maven **3.6.3+** (enforced) |
| CI / tested runtimes | Temurin **17** (the full-suite gate + the nightly ×3) and Temurin **21** (the quick-gate profile on pushes/PRs + the full suite nightly — JDK21, task 27); 21 is also the canonical-baseline runtime. Bytecode stays `release=8` either way |

### Supported platforms

Stated as what has been **run**, not what is expected to work.

| Platform | Status |
|---|---|
| Linux x86_64 | **Tested.** The full-suite gate and the nightly ×3 run on it (`ubuntu-latest`), on Temurin 17 and 21; the benchmark figures in BENCHMARKS.md come from a Linux box. |
| Windows x86_64 | **A CI leg runs the non-stress suite on `windows-latest`** (`ci.yml`, job `windows`, since 2.2.0). Its first run (2026-11-27) came back 1746 run, 25 failed — every failure in the tests themselves: the folder lock's file copied while the storage was open, `/` spelled as the separator, a thread check over the whole JVM ([the triage](tasks/2.2.0/04-os-dependent-paths.md)). The second run (2026-11-28, on `main`) failed in one — a race inside that test, fixed; the third found the one engine defect of the leg so far, the shutdown checkpoint cutting a commit ([task 51](tasks/2.2.0/51-shutdown-checkpoint-commit-race.md)), fixed. The fourth run — the pull request of that fix — was **green: 1749 run, 0 failed**. The fifth, the top-5 wave's pull request, failed in eight of that wave's own tests, never run there before: the separator again (six) and a directory Windows does not make read-only (two — its CI leg skips those two tests); fixed in that branch. The next run on `main` failed in one more: the crash fixture reopening a folder while Windows was still releasing the killed process's lock — a race in the fixture, fixed ([the triage](tasks/2.2.0/04-os-dependent-paths.md), "the lock outlives the kill"). Since that fix the leg is **green in every run that carries it: 10 of 10 on `main`** (2026-11-28..12-01; the latest, 1846 run, 0 failed, 0 errors) and 6 of 6 on the feature branches — the wave's tests included. |
| macOS | **Not tested.** No CI leg runs there. |
| Java 8–11 runtimes | **Not tested by CI.** The bytecode is `release=8` and uses only the Java 8 platform API (H-5), but the suite runs on 17 and 21 only. |

What the 2.2.0 audit ([task 04](tasks/2.2.0/04-os-dependent-paths.md), 88 file, charset and
lock sites) established about the engine's portability: storage paths go through `Path` and
`Files` (the classpath is the only place the separator is spelled out); every write names
its charset — UTF-8, or ISO-8859-1 where `Properties.store` fixes it for the format marker;
the folder lock is a `FileLock`, the same NIO call on POSIX and Windows; and the write-out
asks for an atomic rename and logs one WARN when the filesystem cannot deliver it
(`AtomicMoveNotSupportedException`) — the move is then a plain replace, and a crash during
the swap may lose that file. Filesystems without rename support (FAT, exFAT) therefore trade
the crash-safety contract of § Files and durability for portability; keep the storage folder
on one that supports it (NTFS, ext4, APFS).

### Field types and their stored form

GUIDE § Field types lists what a field may hold; this is the same list as it meets the disk
and an upgrade.

| Type | Stored as | A folder written before 2.2.0 |
|---|---|---|
| primitives and wrappers, `Number` (`BigDecimal`, `BigInteger`, …), `String`, `Character`, `Boolean` | text | reads as before |
| `java.util.Date`, `java.lang.Class`, enums | epoch milliseconds, class name, constant name | reads as before |
| `UUID`, `Instant`, `LocalDate`, `LocalDateTime`, `Duration` | their `toString()` forms (canonical UUID; ISO-8601) | **the field was not written at all** — a save dropped it silently; it reads `null`, as it did before |
| an index over one of the five | — | **the search tree is unreadable** (`invalid state of database`), before and after the upgrade. With the storage closed, remove the index's two tree files (`indexes/XdStorageBTree/XdStorageBTree-<Class>-<index>.yaml`, `…-key_<index>.yaml`); the index answers empty from then on — `executeStructureUpdate` does not repair it. Run `verify` afterwards. |
| any other class | a child object or a reference | reads as before |

Adding a simple type is an engine change (`XdStorageObjectUtils.isSimpleType` and
`XdStorageDefaultSimpleTypeHelper`); applications cannot register one.

### The canonical YAML form (2.2.0, CANYAML)

The records the engine writes are **canonical YAML**: `key: value` mappings, `- `
sequences, single-quoted scalars, **space indentation (two per level)** and LF line
endings. Every standard YAML tool reads a 2.2.0 folder as-is: python-yaml, yq, the IDE
plugins — pinned by the standard-parser acceptance. The ≤2.1.x folders carry the legacy
tab indentation and CRLF; they **read as-is** (the tolerant tokenizer detects the file's
style), `verify()` names the unmigrated files (`TAB-INDENTED FILE`), and each file
migrates to the canonical form on its next rewrite (the lazy PORTREL-style migration).
A file must be ONE style throughout: a mixed-indent file refuses loudly naming the line
(an agent hand-edit that mixes the styles is the error, not something to guess).

### On-disk format compatibility

The format generation is recorded per storage folder in `.xdstorage.meta`
(`formatVersion`; see `XdStorageFormatMeta`):

| Folder was written by | 2.1 library behavior |
|---|---|
| 2.1+ (marker `formatVersion=3`) | opens normally; startup INFO announces `format v3` |
| 2.0 (marker `formatVersion=2`) | opens normally; the one-time **layout migration** runs at open (see "Upgrade from 2.0.0" below) and the marker is rewritten to `3` on success. The journals may carry the 2.0.0-era stacked naming (`<base>.yaml.journal.yaml`) or the sibling spelling — 2.1 replays them and migrates the files into the `journal/` subdirectory automatically; no manual rename |
| 1.x (no marker, files present) | opens with a legacy INFO; **YAML** content additionally requires `acceptMissingEofSentinel(true)` until the first commit rewrites the files; **XML** content opens as-is |
| a **newer** library (marker `formatVersion` > 3) | loud `XdStorageRuntimeException` before any engine state is built — upgrade the library |
| fresh/empty folder | marker `formatVersion=3` written at open |
| a folder with `tx-commit.yaml` (written with `atomicCommits(true)`) | opens normally; without the flag the file is ignored and the prepared batches replay as committed (the pre-marker behavior, no worse); with the flag on, recovery honors the marker ([50](tasks/2.2.0/50-commit-marker-cross-resource-atomicity.md)) |
| a folder written by ≤ 2.1.x (recorded path spellings: absolute, CWD-relative, backupTo-rewritten) | opens normally ([52](tasks/2.2.0/52-portrel-storage-relative-paths.md)): the recorded values resolve through the tail-cut re-anchor against the folder actually opened and migrate to the storage-relative form on the record's next write; `verify()` names the unmigrated ones (`RECORDED PREFIX`) and the copy-redirect shape (`REDIRECT SHAPE`) as warnings; the marker is unchanged — no version bump, the change is additive at the string level |

**Strings with line breaks (2.2.0).** A string that contains a line break is stored in a
line-safe form — double quotes with the escapes `\n`, `\r`, `\"`, `\\` — instead of the
single-quoted form every other string keeps. Nothing else changed: a folder written by any
earlier version opens and reads identically (no earlier version ever wrote a value that
starts with a double quote). The rule goes one way only: **a 2.1.x library must not open a
2.2.0 folder that contains such a string** — it returns that one value mangled (the quotes
and the escapes as literal text), everything else intact. The marker is unchanged
(`formatVersion=3`), so 2.1.x does not refuse on its own; do not downgrade such a folder, or
back it up first (§ Backup and restore). Before 2.2.0 a line break inside a string could not
be stored at all — it corrupted the record.

**Commit-journal batch trailers (2.2.0, docs/tasks/2.2.0/06).** Every batch a 2.2.0 library
appends to a commit journal is followed by one comment line naming its commit serial and its
transaction (`# xdstorage-meta serial=17 tx=<id>`) and then by the usual `# xdstorage-eof`.
Additive: nothing migrates, the sentinel line is unchanged, and a 2.1.x library skips the
trailer as a comment and replays such a journal exactly as before. A 2.2.0 library reads
journals without trailers (every version before it) unchanged. The reader checks each trailer
against its batch and refuses the journal when the two disagree.

The folder is single-writer (exclusive lock); a folder may be read concurrently only by the
owning process. There is no multi-process write access and no down-level writer after a
format bump — that is what the marker check is for.

#### The N-agent topology (MULTIAGENT, task 59 — verified 2026-12-03/04)

Several agents, one storage — the supported shape:

- **ONE writer** (the application holding the folder lock) + **N lock-free
  inspectors** (the CLI `inspect`/`verify`/`recipe`/`export-json` — no locks taken,
  no writes; the folder stays byte-identical, pinned).
- **The live reports**: an inspector on a LIVE folder answers `IN USE` in the
  findings and — since the 59 live-counts fix — carries the journal-carried records
  (`journalRecords` + `estimatedRecords`; the base `records` keep their pinned
  meaning). The live counts are estimates; the closed-folder numbers are exact.
- **The second writer refuses loudly** with the holder's identity
  (`XdStorageInUseException: … lock file says: pid=…`) — that pid IS the
  coordination signal: the agent that needs to write waits for the holder to close,
  then retries.
- **The hand-off**: the writer closes → the next writer opens (no locks left); the
  fan-out per agent = `backupTo` (the self-contained copies — each agent reads its
  own copy with zero contention).
- **The multi-writer stays out** (the server mode = task 09, the cross-process =
  task 20 — the 2.3.0 design round).

### Upgrade from 2.0.0 (task 51 LAYOUTMIG)

The 2.1.0 on-disk **layout** moved the id-index, references, search-index and B+Tree infra
files into a dedicated `indexes/` subdirectory. The content format is unchanged; the layout
generation is stamped in `.xdstorage.meta` (`formatVersion=3`).

**The upgrade procedure:**
1. Close the 2.0.0 process cleanly (or accept that a dirty close leaves un-checkpointed
   journal tails — the migration handles both; a backup is still recommended: `cp -r` while
   closed).
2. Open the same folder with 2.1.0. The one-time migration runs at open, before any resource:
   - the interim `index/` directory → `indexes/`;
   - `data/<Class>/index.yaml` (the id-index), `data/<Class>/references.yaml` (the
     StoreAsSingleObject classes), `data/<Class>/<indexName>.yaml` (the search bases) →
     `indexes/<Class>/`;
   - `data/XdStorageBTree/` and `data/XdStorageBTreeNode/` → `indexes/`.
3. The **data fragments stay in `data/`** (their paths are persisted inside the id-index
   payload — moving them would orphan every record; the fragments do not move, so the
   payload keeps resolving). The stacked 2.0.0 journals stay in place too — each resource's
   first `prepare` replays and settles them into `journal/` automatically (task 24). All
   commit journals — including the id-index and search-key ones — live under
   `data/<Class>/journal/` (task 54): a 2.1.0-dev folder whose index journals sit under
   `indexes/` settles them into `data/<Class>/journal/` lazily at the first prepare; a
   2.0.0 folder has no index journals at all (W-4a/W-4b are 2.1.0 features).
4. After a full success the format marker is rewritten `2 → 3`. From then on **a 2.0.0
   library refuses the folder loudly** (the newer-format gate) — the downgrade refusal is
   enforced by the stamp.

**Crash tolerance:** the migration is a sequence of idempotent steps (each checks
source-exists/dest-absent). A crash mid-migration leaves a half-migrated folder with the
marker still at `2`; the next open detects the remainder structurally and completes it
(pinned by the crash-matrix tests on the golden 2.0.0 fixture).

**Failure policy:** any unmovable file (a Windows lock, permissions) = a loud open refusal
(`LAYOUTMIG` in the message). Continuing with a half-moved index would surface as a silently
empty id index and the first save would overwrite the fragment-0 content — a refused open is
the safe behavior. Resolve the file lock / permissions and reopen.

**Known limitations:** (1) the id-index payload stores fragment paths verbatim — a folder
created with a RELATIVE folder path stays relocatable, a folder created with an ABSOLUTE path
relocates only via takeover (task 24); (2) an index literally named like a data fragment
(`<Class>`/`<Class>-…`) would stay behind and surface as an empty index — verify after the
upgrade (`XdStorageProvider.verify`); (3) the 2.0.0-era folders written on Windows may carry
OS-separated payload paths — verify on Windows before relying on the upgrade there.

### Migrating a 1.x folder that used `FilesFormat.JSON`

The 1.x `JSON` constant actually wrote **XML content** into `.json`-named files. Migrate:

```bash
# storage shut down, folder at ./data/db:
find ./data/db -name '*.json' -exec bash -c 'mv "$1" "${1%.json}.xml"' _ {} \;
```

then open with `FilesFormat.XML`. (For YAML-era folders there is nothing to rename.) Both
steps — this rename at any depth, and the EOF sentinel for YAML-era files — are what
`XdToolsCli migrate --script builtin:v1-to-v2` does (§ Schema migration).

### Schema migration — the `schema-diff` and `migrate` tools (task 17)

Two command-line tools for an operator. Both print their report to stdout and give their
verdict as the exit status.

#### `schema-diff` — compare what two folders store, or a folder and the live classes

```bash
# two folders:
java -jar xdstorage-tools-2.2.0.jar schema-diff ./old-db ./new-db

# a folder against the live classes (the classes must be on the tool's classpath):
java -jar xdstorage-tools-2.2.0.jar schema-diff ./my-db \
    --against-classes com.example.Order com.example.Customer

# JSON for pipelines:
java -jar xdstorage-tools-2.2.0.jar schema-diff ./old-db ./new-db --json
```

**What a folder stores — and what it does not.** The engine keeps no schema apart from its
records. A class's structure — fields with their types, the search indexes, the storage
policy — is written only when the application ran `executeStructureUpdate(Class)` for that
class, as one record in `structure/XdStorageClassStructure.yaml`. `schema-diff` compares
those records and nothing else. A folder without that file has nothing to compare: the tool
says so on stderr, prints `nothing to compare` and exits 0 — it does not report classes as
added or removed on that account. Classes whose data is in the folder without a stored
structure are named in the note.

Output, one line per change: `<class> <CLASS|FIELD|IDX|POLICY> <ADDED|REMOVED|CHANGED> <details>`
— for example `com.example.Order FIELD ADDED status String` or
`com.example.Customer IDX ADDED byName/active Boolean`. `--json` prints the same as a JSON
array (notes go to stderr).

Exit codes: 0 no differences, or nothing to compare; 1 differences found; 2 usage; 3 a folder
cannot be read — missing, unreadable, or XML-format (YAML folders only).

#### `migrate` — bring a 1.x folder to the form this library opens by default

```bash
java -jar xdstorage-tools-2.2.0.jar migrate ./my-db --dry-run
java -jar xdstorage-tools-2.2.0.jar migrate ./my-db [--script builtin:v1-to-v2]
```

The only script, `builtin:v1-to-v2`, works on the folder's files; no entity class is needed
on the classpath. It:

1. renames every `*.json` file, at any depth, to `*.xml` — the 1.x `JSON` constant wrote XML
   under that name (§ Migrating a 1.x folder that used `FilesFormat.JSON`);
2. appends the end-of-file sentinel `# xdstorage-eof` to every YAML file that lacks it. Every
   file the engine writes ends with that line, and the default configuration refuses a file
   without it as truncated (§ Files and durability);
3. opens the folder with the default configuration — for an XML folder without journaling,
   since that format does not journal — which also runs the 2.0.0 layout migration when the
   marker says `formatVersion=2`; closes it; and runs `XdStorageProvider.verify`.

The result opens with the default configuration. A 1.x folder stays without a format marker,
as the engine keeps it, so `verify` reports WARNINGS for the marker alone.

**It cannot tell a truncated 1.x file from a whole one:** the sentinel is appended on the
same reading the lenient open gives the file — complete. Keep a copy of the folder until the
result is verified. `--dry-run` prints the plan and leaves the folder byte for byte; a second
run finds nothing to do.

Exit codes: 0 migrated or nothing to migrate (`--dry-run` with nothing to do); 1 `--dry-run`
found work; 2 usage; 3 the folder is in use, a step failed, or the result does not verify.

**What it does not do:** transform record content or run structure updates — those stay with
the application (`executeStructureUpdate`, GUIDE § Structure updates).

### Support and deprecation policy

- **Semver**: MAJOR = API or on-disk format break; MINOR = features, config-default changes,
  format additions; PATCH = fixes. Format generation bumps are MINOR events (they are
  additive); format *removals* are MAJOR.
- **Deprecation policy**: a deprecated API or format keeps read/write support for at least
  two MINOR releases before removal, with the removal and its migration recipe in
  CHANGELOG.md.
- **Flake transparency**: known rare stress flakes are tracked publicly in
  [FLAKY.md](history/FLAKY.md); a release ships either with zero open rows or with the open rows
  named in its release notes (2.0.0: the BTreeStress full-suite-load contention row, Track B3).
- **Performance contract**: numbers and baselines live in [BENCHMARKS.md](BENCHMARKS.md);
  a release that regresses a benchmark scenario >25% vs the recorded baseline is called out
  in its release notes.



## Tooling (2.2.0, the consolidated CLI)

The operations CLI ships as **one shaded jar** (`tools/xdstorage-tools` — built against
the installed engine; **published to Maven Central since 2.2.0 as
`io.github.xdstorage:xdstorage-tools`** — the self-contained `java -jar` download;
use it as a COMMAND, not a dependency — the shaded jar embeds the engine's classes) — built against
the installed engine: `mvn install -DskipTests` at the root, `mvn package` in the module):

    java -jar xdstorage-tools-2.2.0.jar <command> [args] [--json]

**The 11 subcommands** (the uniform exit contract: 0 = success/no work, 1 = actionable
findings, 2 = usage error, 3 = storage/generation failure):

| command | args | what it does |
|---|---|---|
| `verify <folder>` | the folder | the read-only integrity walk (S-1, journals, counts, litter) |
| `inspect <folder>` | the folder | the read-only survey: per-class counts, findings — no locks, no writes |
| `describe <folder>` | the folder | the model metadata (MODEL.yaml): the classes, the fields with the types/roles, the enum values, the relations, the indexes (DATACLI 83) — exit 1 = no model yet |
| `export-data <folder> <out>` | the folder, the out file | the RECORDS as JSON, per class, the fields as stored — a snapshot read (DATACLI 83) |
| `import-data <folder> <export-json> [--batch=N]` | the folder, the export file | the record-level restore: the ids preserved, one tx per batch, the failures reported — the FTS auto-embeds on the saves (47 FTS) |
| `fts-rebuild <folder> [--batch=N]` | the folder | the bulk re-embed of the FTS-declaring classes — the analyzer-change migration / the stale-index heal (47 FTS) |
| `export-json <folder> <out>` | the folder, the out file | the SURVEY as a JSON file (the counts/verdict — the records live in `export-data`) |
| `backup <src> <dest>` | the src, the dest | the quiesced self-contained copy |
| `recipe <folder>` | the folder | the recovery recipe for the detected state |
| `migrate <folder> [flags]` | the folder | the migration recipe (dry-run first) |
| `schema-diff <a> <b>` | two folders | the two-folder schema comparison |
| `compact <folder> [name]` | the folder | force-checkpoint every journal |
| `generate-wrappers [flags]` | the build flags | the build-time wrapper generation (the FP-3 path) |

`--json` on `verify`/`inspect`/`recipe`/`schema-diff` = the machine-readable output for
pipelines and agents. The legacy standalone main-classes
(`XdStorageMigrate`/`XdStorageSchemaDiff`/`GenerateWrappers`/`Compact`) left the main
jar — their entry points are now `XdToolsCli` subcommands (the exit codes remapped to
the uniform contract; disclosed in the CHANGELOG).

The agent library surface (`XdAgentStore.inspect/recipe/toJson/describe/exportData`)
ships in the main jar — see GUIDE § XdStorage as an agent memory store. The storage
folder carries its own MODEL.yaml (the engine writes it at the creation/open: the
classes, the fields, the enums, the relations, the id-block semantics, the
«read freely — write through the app» contract) — an agent's first command on a
foreign folder is `describe`.

### The agent adoption walkthrough (the runnable story)

The whole adoption path a fresh agent walks — **clone → build everything from source →
author the entities → create the storage → write → generate the wrappers → drive the
CLI → the adverse checks** — is one fail-fast script with an assertion after every step:

    bash scripts/agent-lifecycle.sh          # VOL=small (1,440 moons); VOL=large for ×10

The fixture it drives (3 entities — `XdGalaxy` → `XdPlanet` → `XdMoon`, nested
collections with `@XdStorageAutoSave`, the long composition strings exercising the
line-safe scalar form) lives in `scripts/agent-lifecycle/`; the app is one source file
(`UniverseWriter.java`). Nothing is downloaded from Central: the script installs the
engine from the working tree, builds the shaded CLI jar from the module, and compiles
the entities against the result — the build-from-source proof is part of the scenario.

What each phase proves (every step asserts, the script dies loudly on the first miss):

| phase | the seam it walks |
|---|---|
| 0 | `mvn install` + the shaded jar builds; `--help` lists all 9 subcommands |
| 1 | the agent's entities compile against the installed engine alone |
| 2 | write 3×40×12 records; the reopen reads every entity back field-equal |
| 3 | GenerateWrappers from the CLI path; the manifest exists; the reopen serves through the wrapper path |
| 4 | verify / inspect --json / export-json / recipe / backup (the copy reopens and counts) / schema-diff — all through the one shaded jar |
| 5a | a REAL entity shape change regenerates the stale wrapper (the SHAPE-digest fingerprint: a mere recompile stays «already current») |
| 5b | the trust gate's postures: the bare strict open serves the app's own nested folder (the named-closure trust); the declaration flow still works; an injected `com.attacker.Evil` spelling refuses, named |

Two defects the walkthrough surfaced on 2026-12-04 are FIXED in 2.2.0 (see
docs/tasks/2.2.0/57): the strict posture over-refused the folder's own nested-entity
spellings (the trust set missed them — now the NAMED class's closure is trusted at
the metadata build), and verify reported COMMIT JOURNAL TORN on a healthy reopened
folder (the empty `tx-commit.yaml` — the designed retained-nothing form the sentinel
check did not accept). The script's asserts are strict now: a verify warning on the
healthy folder, or a strict-read refusal of the app's own classes, is a regression.

The trust boundary (2.2.0/37): opening a folder resolves its OWN declared classes and
the types they embed (value objects, enums, collection and map element classes); a foreign
class name refuses loudly naming the class (the refusal is the message of the checked
exception, `XdStorageTrustBoundaryException` its cause). The deliberate foreign-folder
reads: `XdStorageConfig.builder().allowForeignClasses(true)`.
