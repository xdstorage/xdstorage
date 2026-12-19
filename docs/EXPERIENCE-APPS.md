# EXPERIENCE-APPS — writing applications on XdStorage: what works, what surprises, what to ask for

From three real applications: the task manager (the single-command CLI with
JSON for the agents, the shell, the Swing window; 185+ tests on the real
engine), the task board (its graphical sibling), and the solar-system universe
(the lean CLI + the 3D viewer; ~250 lines of service + 400 of viewer). The
companion documents: [EXPERIENCE-MODEL](EXPERIENCE-MODEL.md),
[EXPERIENCE-TOOLS](EXPERIENCE-TOOLS.md), [EXPERIENCE-DIRECT](EXPERIENCE-DIRECT.md).

## What is convenient

- **The facade is small** (two entry types): `IXdFileStorage` + `XdStorageProvider`
  + the transactions — an application learns the whole surface in an hour.
- **The explicit transaction model**: begin(timeout) → operate → commit /
  rollback; the read-your-own-writes inside; the MVCC snapshots across. No
  hidden sessions, no lazy-loading traps beyond the documented lazy getters.
  Two flags govern the durability shape: `atomicCommits` (default on) turns
  the transaction-coordinator journal on/off; `durableWrites` (default off)
  turns the commit-point fsync on/off — together they pick the crash tier
  (see docs/analysis/TX-JOURNAL-DESIGN.md).
- **The exception surface is designed** (pinned by the EXSURF proxy): the CRUD
  throws the checked `XdStorageException` family; commit/rollback throw the
  UNCHECKED (a commit failure cannot be caught-and-continued); the collections
  come back never-null; the refusals name the problem.
- **The loud refusals on the misuse**: the tx-free load, the null predicate,
  the save of an existing record, the FK vetoes at commit — every one saved a
  debugging session.
- **The wrapped graphs are working objects**: the lazy getters
  (`@XdStorageLoadByGetMethod`) let the viewer code read
  `universe.getClusters().get(0).getGalaxies()...` — a four-level walk in one
  transaction reads like the domain, not like the storage calls.
- **The data doubles as the interface**: the same YAML folder feeds the CLI,
  the Swing GUI, the 3D viewer and the raw inspection — three views of one
  truth, no sync layer.

## What surprised us

- **Every load needs a transaction** — «method must be executed in
  transaction» is the first error every new code path hits. Wrap the reads;
  `rollback()` in a `finally` for the read-only operations.
- **The thread-bound transaction**: the lazy getters bind to the CALLING
  THREAD's transaction — a background loader must do all the lazy walks on its
  own thread (our viewer's loader does the whole snapshot in one tx, then
  hands plain records to the render thread).
- **The engine creates a folder SILENTLY** — `newOrGetFileStorage` on a wrong
  path = a new empty base at a plausible-looking location (we shipped an
  orphan skeleton once, and a wrong-CWD run created a second base). The
  application must check `Files.exists` and print the creation loudly.
- **The JVM-per-command cost**: the one-command-one-process CLI design costs
  ~1.5 s a call — a 700-command population run needs the batch mode (one
  process, the whole |-delimited catalog).
- **The id blocks jump across the processes** (100 per class per open): the
  ids are not consecutive after a script of CLI commands — fine, but surprising
  the first time.
- **The engine's `getVersion()` exists** — read it and print it at the startup;
  the mixed-version confusion is real (the shaded jar vs the installed engine).

## The recipes (all battle-tested)

**The service pattern** (the reference: `examples/solar-system` SolarSystem):
```java
public X addX(final X x, final String parentName) throws XdStorageException {
    final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
    try {
        final Parent p = parentByNameTx(parentName, tx);     // decide BEFORE the first write
        if (p == null) { tx.rollback(); throw new XdStorageException("no parent '" + parentName + "'"); }
        x.setParent(p); p.getChildren().add(x);
        storage.update(p, tx);                               // the cascade upserts
        storage.commitTransaction(tx);
        return x;
    } catch (final RuntimeException e) { tx.rollback(); throw e; }
}
```
The reads: one transaction per operation, the fields copied out, `rollback()`
in the `finally` for the read-only; the tx-scoped consumers (`lazyStar(name,
consumer)`) for the lazy-walk code.

**The rankings without the second index**: load all + sort in the service
(`topByRadius(clazz, n, extractor)`) — milliseconds at the curated scale; the
index-driven ranges are the upgrade path, not the MVP.

**The bulk seeding**: the `batch FILE` command — one process, the
`|`-delimited catalog, the systems created on the first mention; 560 records
in seconds.

**The path discipline**: the ABSOLUTE base path always (an env var or next to
the jar), the loud «creating a new one» when the folder is absent, and the
population scripts refuse an existing base (the non-unique indexes would
silently duplicate).

**The application twins**: the CLI and the GUI sharing one service class — the
CLI verifies what the GUI shows; the 3D viewer reads the same snapshot API.

## What is missing — THE TASKS (filed: tasks/2.3.0/12)

1. **The loud tx-free-lazy refusal** (Q9) — the generated wrapper NPEs today;
   the engine owes «the lazy access requires a bound transaction».
2. **The undeclared-index-name loudness promotion** (2.3.0/10 F-B) — the
   silent empty must become the named exception.
3. **The multi-index per class** (Q1/Q2) — the rankings and the enum filters
   want their own indexes; the scan+sort carries the MVP.
4. **The unique-index flag + the veto** (Q10) — the famous names duplicate
   silently today.
5. **The null-criterion search** (Q3) — `IS NULL` for the rogue/interstellar
   queries; the FK reverse tree could serve it.
6. **The engine-side bulk insert** — the batch command pattern is
   application-side; an engine `save(Collection, tx)` with the deferred index
   maintenance would multiply the seeding throughput.

## The first-hour checklist

1. The model checklist (EXPERIENCE-MODEL) → the classes compile.
2. The service pattern above → the writes route through one place.
3. The reads tx-wrapped; the lazy walks on the owning thread.
4. The logback.xml in the first commit (the codegen DEBUG flood otherwise).
5. The absolute base path + the loud creation notice.
6. The suite: the round-trip pins on a @TempDir base (the model contract never
   trusts the happy path).
7. `inspect --json` from the tools as the parity anchor from day one.
