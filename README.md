# XdStorage

**Shared memory for multiple AI agents:** typed records, transactions without
lost updates, human-readable YAML files you can see in git.

One process — the sidecar — holds the write seat; every agent connects over
MCP and writes to the same memory. Lost updates are impossible (the bounded
queue + the idempotent keys), the records are typed (the model, not the free
JSON), and the whole memory is a folder of readable YAML you can grep, diff,
and commit.

## Five minutes to a working agent memory

```bash
# 1. The jar — no build, from Maven Central
curl -O https://repo1.maven.org/maven2/io/github/xdstorage/xdstorage-tools/2.3.0/xdstorage-tools-2.3.0.jar

# 2. The sidecar — the single writer holding the memory folder
java -jar xdstorage-tools-2.3.0.jar sidecar ~/agents-memory --port 18096 --write &

# 3. The MCP bridge (the SSE→stdio chain, auto-respawning)
bash scripts/mcp_bridge_supervisor.sh ~/agents-memory 9902 http://127.0.0.1:18096/write &
MCP_UPSTREAM=http://127.0.0.1:9902 MCP_CORS_PORT=9903 python3 scripts/mcp_cors_bridge.py &
```

**The MCP configs — copy-paste:**

```bash
# Claude Code
claude mcp add --transport http memory http://127.0.0.1:9903/mcp
```

```json
// Cursor (.cursor/mcp.json) and Qwen — the same URL:
{ "mcpServers": { "memory": { "url": "http://127.0.0.1:9903/mcp" } } }
```

**Two agents, one memory, zero lost updates** — the 30-second demo:

```bash
# agent A and agent B write concurrently (the same memory, the same moment)
for i in 1 2 3; do
  curl -s -X POST http://127.0.0.1:18096/document -H 'Content-Type: application/json' \
    -d "{\"slug\":\"agent-a-$i\",\"description\":\"from A $i\",\"body\":\"note A $i\",\"tags\":\"agent-a\"}" &
  curl -s -X POST http://127.0.0.1:18096/document -H 'Content-Type: application/json' \
    -d "{\"slug\":\"agent-b-$i\",\"description\":\"from B $i\",\"body\":\"note B $i\",\"tags\":\"agent-b\"}" &
done; wait
# the read shows ALL six — nothing lost:
curl -s "http://127.0.0.1:18096/recent?class=DocumentEntry&n=10" | grep -oE '"count":[0-9]+'
```

The honest constraints for humans and agents: [LIMITATIONS](docs/LIMITATIONS.md).

---

**XdStorage is also an embedded, file-backed **object storage for Java**. Annotated JavaBeans are
persisted into a folder of human-readable files with **ACID transactions, MVCC snapshot reads,
secondary and child indexes, a criteria-based search engine, triggers, and pluggable on-disk
formats** (YAML, XML). No server, no native code, no external dependency — the database lives
next to your application, in one folder you can back up with `cp -r`. Because the format is
readable, the database is **machine-readable too**: grep it in a script, diff it in a code
review, commit it as a test fixture, or point an AI agent at it with no transformation layer.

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

The asserted lifecycle lives in [`QuickstartTest`](examples/quickstart/src/test/java/quickstart/QuickstartTest.java):
open → save → indexed query → commit → reopen from disk → load again → shutdown.
In a query, the primary criterion evaluates against the index's **first** field (here the
ship's `name`), not the object id. `explain()` shows the query plan before running it —
[GUIDE § The search engine](docs/GUIDE.md#search-engine).

From Maven Central (Java 8+ bytecode; runtime dependencies: `slf4j-api` and `commons-lang3`
only — no logging backend ships, bind your own):

```xml
<dependency>
    <groupId>io.github.xdstorage</groupId>
    <artifactId>xdstorage</artifactId>
    <version>2.3.0</version>
</dependency>
```

On a JDK the engine compiles the wrapper classes it needs itself. On a **JRE**, or from a
read-only directory, generate them at build time with the `xdstorage-codegen-maven-plugin`
— [EMBEDDING § Running on a JRE](docs/EMBEDDING.md#running-on-a-jre).

## When to take it

- Your data is naturally an **object graph of JavaBeans** — documents with children, catalogs,
  configs, work queues, domain events — and a mapping layer (JDBC/ORM) is the overhead you are
  deleting.
- Scale fits **10⁴–10⁵ objects per class** — a few GB of folder at most.
- Writes run ~10³–10⁴ transactions/s journaled; reads are point-lookup-heavy and
  microsecond-fast from the index.
- **Operability matters**: files you can `cat`, `grep` and diff in code review, `cp -r`
  backups, no DBA, no native library, Java 8 bytecode.
- You want **ACID + snapshot reads + triggers without a server** — ORM-like semantics without
  ORM's runtime cost and schema.

## When not (yet)

- You need **sustained hot-write throughput** of a raw KV store, or multi-GB / heap-independent
  datasets → RocksDB / MapDB. The numbers:
  [DECISION-GUIDE § Where XdStorage loses today](docs/DECISION-GUIDE.md#where-xdstorage-loses-today-read-before-committing).
- **Multiple processes** must share one store — a folder is exclusively locked → Chronicle Map,
  or put a server in front.
- You need **SQL, joins or analytics** → H2 / SQLite. The full-text search landed in 2.3.0 —
  the word-family matching, the fuzzy correction, the BM25 rank. For phrase/proximity queries
  and the Lucene analyzer ecosystem, stay with Lucene.
- You need **agent memory with pictures** → `@XdStorageBlob` paragraphs + `memory_read_image` (2.3.0).
- You need **search by meaning** → `@XdStorageVector` + `findNearest`: your model embeds, the engine
  answers the exact cosine kNN (2.3.0).
- You need **many agents on one memory** → the sidecar + MCP: the bounded queue, the idempotent
  writes ([Two bases as MCP](docs/MCP-TWO-BASES.md)) (2.3.0).
- The honest constraints page for humans and agents: [LIMITATIONS](docs/LIMITATIONS.md).
- You run **Graal native-image** — not tested. JRE-only containers are fine: generate the
  wrappers at build time, no JDK at runtime
  ([EMBEDDING § Running on a JRE](docs/EMBEDDING.md#running-on-a-jre)).
- You require multi-year vendor-support guarantees — a young single-maintainer project. Judge
  the test estate, the published benchmark runs and the known-flakes documentation on their merits.

## How it compares

| | Model | Transactions | What you build yourself |
|---|---|---|---|
| **XdStorage** | annotated POJO graphs | ACID 2PC, MVCC snapshots, triggers inside the commit | nothing — the annotated class *is* the schema |
| H2 / SQLite / HSQLDB | relational | full ACID | schema + a JDBC/ORM mapping layer |
| MapDB | `Map`/`Set` over a pluggable store | optional ACID | serialization, indexing, query layer |
| Xodus | KV snapshots + entity store | ACID, MVCC | the object-graph layout; typed queries live in a separate layer |
| EclipseStore | native Java object graphs | lazy load/save, no query or MVCC layer | indexing, querying |
| RocksDB | LSM key-value, `byte[]` | atomic write batches only | the entire object/query layer (+ a JNI dependency) |

The full table, the sourced numbers and the where-it-wins analysis:
[DECISION-GUIDE](docs/DECISION-GUIDE.md).

## The limits, in one place

- **Write throughput** is one to two orders below raw KV stores. The small-write cost is flat
  across the design point; the remaining frontiers are the sustained multi-writer rate and the
  relation-write path. Numbers: [DECISION-GUIDE § Where XdStorage loses today](docs/DECISION-GUIDE.md#where-xdstorage-loses-today-read-before-committing).
- **A power loss loses the recent commits by default.** The defaults are process-crash-safe;
  fsync-grade durability is opt-in and costs accordingly
  ([EMBEDDING § Durability](docs/EMBEDDING.md)).
- **Heap ≈ working set**, and **one process owns the folder**. The full boundary list lives in
  the DECISION-GUIDE section above.

Deploying, configuring, operating (for evaluating teams): [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md).

## One route to the docs

**The rule: one question — one document.** The full shelf map with the three shelves
(start / by task / maintainer): [docs/README.md](docs/README.md).

| I want to… | read |
|---|---|
| store and read objects — the full reference | [GUIDE](docs/GUIDE.md) |
| define a data model without stepping on the traps | [MODEL-GUIDE](docs/MODEL-GUIDE.md) |
| search, index and order properly | [SEARCH-GUIDE](docs/SEARCH-GUIDE.md) |
| write an application on it, fast | [EXPERIENCE-APPS](docs/EXPERIENCE-APPS.md) |
| embed it: the lifecycle, the threads, the durability, the JRE | [EMBEDDING](docs/EMBEDDING.md) |
| know whether it is fast enough for me | [DECISION-GUIDE](docs/DECISION-GUIDE.md) |
| operate a folder — or give agents a shared memory | [AGENT-ACCESS-GUIDE](docs/AGENT-ACCESS-GUIDE.md) |
| drive it as an AI agent | [AGENTS-GUIDE](docs/AGENTS-GUIDE.md) |
| mount it as MCP — the tool reference, the transports | [MCP_DOCUMENTATION](docs/MCP_DOCUMENTATION.md) |
| run the two-base agent chains (the supervisor bridge — experimental) | [MCP-TWO-BASES](docs/MCP-TWO-BASES.md) |
| know what changed and what broke | [CHANGELOG](CHANGELOG.md) |
| run something end to end right now | [examples/quickstart](examples/quickstart/README.md) |
| see a worked application | [examples/task-manager](examples/task-manager/README.md) |

## Building and testing

```bash
mvn clean test     # full suite (unit + integration + stress), single fork with -Xmx2g
mvn install        # build the jar and install it locally
mvn -Prelease -Dgpg.skip=true verify   # release-shaped build: binary + sources + javadoc jars
```

- The build pins `--release 8` and enforces JDK 17+ / Maven 3.6.3+.
- Tested runtimes (CI): Temurin 17 (the full-suite gate on every push, the nightly ×3) and
  Temurin 21 (the quick gate on pushes, the full suite nightly).
- Rare stress flakes under extreme load are documented in [docs/history/FLAKY.md](docs/history/FLAKY.md).
- Releases are cut by pushing a `v*` tag (`.github/workflows/release.yml`); the procedure is
  [docs/history/RELEASE-PLAN.md](docs/history/RELEASE-PLAN.md).

## Contributing

Inbound contributions are licensed under the project's Apache-2.0 license (the inbound=outbound
default; no CLA). Pull requests welcome: keep the change focused, add or pin a test for the
behavior, and run `mvn clean test` before opening. The DCO `Signed-off-by` line is appreciated
but not required.
