---
title: "[2.2.0][AGELIFE] The agent-lifecycle local integration test: an agent builds the tools from source, authors a universe schema, fills the storage, generates the wrappers and drives the CLI"
labels: [2.2.0-train, P2, testing, docs]
status: done (2026-12-04: the script green end-to-end VOL=small + VOL=large with the TIGHTENED asserts; ALL THREE engine findings FIXED same-day by the maintainer's word — the red-before pins/probes → the fixes → the gates ×3 1881)
---

## Summary

One end-to-end LOCAL scenario that walks the exact path a fresh agent walks: **clone →
build everything from source → author the entities → create the storage → write the
universe → generate the wrappers → drive the CLI** — with an assertion after every
step. Not a surefire test (it orchestrates builds; minutes long, Maven-in-Maven) — a
**fail-fast script** (`scripts/agent-lifecycle.sh`) a human or an agent runs locally,
plus the EMBEDDING walkthrough documenting it. The scenario doubles as the
build-from-source proof: the utilities are NOT downloaded from Central — the agent
compiles them from this repo.

## Why

- Everything the scenario touches is individually tested (the wrappers — task 08; the
  CLI — task 16/56; the trust gate — 37; PORTREL copies) — but the CHAIN has never been
  walked end-to-end: a tool built from a stale engine, a fingerprint rejected at load,
  a wrapper written to the wrong output dir, a JSON export of a wrapper-served read —
  these are seams between the tested pieces, invisible to each piece's own tests.
- The agent-store positioning makes this the DEMO: «the walkthrough an agent reproduces
  to adopt XdStorage locally» is the announcement-ready story (the quickstart's
  run-on-jre.sh precedent, but agent-first and built from source).

## The scenario in detail (the script's phases, each with its assertions)

**Phase 0 — build everything from source** (the agent «сам собирает утилиты»):

    mvn install -DskipTests                                   # the engine 2.2.0 → the local repo
    mvn -f tools/xdstorage-tools package                      # the shaded CLI jar
    # (the codegen plugin needs no build for the CLI path — GenerateWrappers runs
    #  from the engine jar; the MAVEN-plugin path is the optional variant, see below)

    Assert: the shaded jar exists; `java -jar tools/…/xdstorage-tools-2.2.0.jar --help`
    exits 0 and lists the 9 subcommands.

**Phase 1 — the agent authors the universe schema** (the FIXED fixture sources, kept in
`scripts/agent-lifecycle/entities/` — deterministic, reviewed, ~60 lines total):

    XdGalaxy  — name, age; @XdStorageAutoSave + @XdStorageParentObject → the planets
    XdPlanet  — name, mass, radius, discovery date, a titleIdx search index; → the moons
    XdMoon    — name, radius, the composition string (the long values exercise task 40's
                line-safe form)

    javac -cp xdstorage-2.2.0.jar:<deps> -d agent-classes entities/*.java
    (the deps resolved once via mvn dependency:build-classpath)

    Assert: agent-classes contains the three compiled entities.

**Phase 2 — create the storage and write the universe** (the agent's tiny app, one
source file, compiled against the engine + the entities):

    the app: open ./universe-db → 3 galaxies × 40 planets × 12 moons ≈ 1,470 records,
    the volume parameterized (VOL=small|large — the large arm ×10 for the index/journal
    exercise); clean shutdown.

    Assert: data/XdGalaxy/ etc. exist with the record counts; the commit journal ends
    with the sentinel; **a reopen reads every entity back field-equal** (the app's
    second mode: load-all-compare).

**Phase 3 — the wrapper generation (the agent builds and runs the utility)**:

    java -cp xdstorage-2.2.0.jar:<deps> io.github.xdstorage.tools.GenerateWrappers \
        --output agent-classes agent-classes            # the roots scan the entity classes

    Assert: the wrapper classes + the manifest exist for every entity; **the engine
    LOADS the wrappers** (the fingerprint accepted — task 08's discipline); the
    reopen-with-wrappers run exercises the lazy getters (the planets arrive through
    the wrapper path, not bare).

**Phase 4 — the agent drives the CLI** (every command through the shaded jar; --json
where structured):

    verify ./universe-db                 → exit 0 (clean)
    inspect ./universe-db --json         → the classes/counts visible; the JSON parses
    export-json ./universe-db out.json   → the universe readable from the export alone
    recipe ./universe-db --json          → «no findings» verdict
    backup ./universe-db backup-db       → PORTREL: the copy stands alone
    (reopen backup-db and count)         → the counts match the source
    schema-diff ./universe-db backup-db  → no differences

**Phase 5 — the adverse checks** (the honest seams):

    - the stale-wrapper update: change one entity field → re-run GenerateWrappers →
      the fingerprint regenerates (task 08's «compiled over on a JDK» pin);
    - the trust gate: drop an unknown-class record into the folder → the named loud
      refusal (task 37's gate, as the agent would meet it);
    - the read-only inspect on the live (open) folder: no locks taken, the files
      untouched (the agent-line's lock-free contract).

## How to package

1. `scripts/agent-lifecycle.sh` — bash, `set -euo pipefail`, every phase's asserts
   inline (the fail-fast messages name the phase), the volume/arm as `VOL=small|large`,
   the scratch dir cleaned per run. The Windows twin = the follow-up (the friend's
   round; the StoragePaths conventions apply).
2. `scripts/agent-lifecycle/entities/*.java` + `app/UniverseWriter.java` — the fixed
   fixture sources (reviewed; the deterministic data, no randomness).
3. EMBEDDING: «The agent adoption walkthrough» — the narrative version of the script
   (the announcement-ready story).
4. The CI wiring: NOT in the default gate (the Maven-in-script minutes); the decision
   recorded — the candidate is the nightly's tail or a manual workflow_dispatch job
   after the script stabilizes.

## Out of scope

The Windows batch twin (the follow-up); the CI wiring (recorded above); the maven-plugin
variant of phase 3 (the GenerateWrappers CLI path is the canonical one for a standalone
agent; the plugin path is the task-08 quickstart's own story); the server-mode and
cross-process questions (09/20).

## Acceptance criteria

- [x] The script green end-to-end (VOL=small + VOL=large; the fresh-checkout run is
      the maintainer's own step — the script builds everything from the working tree).
- [x] Every phase's assertion is a real check (the counts, the fingerprint, the JSON
      parse, the copy reopen) — not an exit-code-only pass.
- [x] The stale-wrapper and trust-gate adverse checks behave as documented — see the
      deviations: the fingerprint is a SHAPE digest (a mere recompile stays «already
      current», the check flips it with a REAL shape change in a scratch copy), and
      the trust gate needed the three-posture shape below.
- [x] EMBEDDING's walkthrough published; the script referenced from README's tooling
      mention.
- [ ] The full suite ×3 stays green (the script lives outside surefire) — the 57
      change-set touches no engine/test code (scripts/ + docs only); the closing
      gates of 56 (88b4e56) cover the code the script exercises. One full-suite run
      accompanies the commit.

## THE TWO FINDINGS (the IT did its job — the seams the piece tests cannot see)

BOTH FIXED 2026-12-04 by the maintainer's word («Делаем… качественно и без
промежуточных шагов» — the 2.2.0 agent-ready bar): the red-before pins → the fixes →
the green pins → the gate ×3 → the AGELIFE script re-run with the TIGHTENED asserts
(verify = exit 0 strict; the bare strict read serves).

### FINDING #1 — the trust gate over-refuses the folder's OWN nested entities (TRUSTBDY) — FIXED

The strict posture (the DEFAULT — no `allowForeignClasses`) from a fresh JVM refused
`entities.XdPlanet` — a class the folder's own data files declare (the
`class: 'entities.XdPlanet'` spellings inside `data/XdGalaxy/*.yaml`). THE MECHANICS:
the trust set = the `data/`+`indexes/` DIRECTORY NAMES (the top-level classes only)
plus the structure-record stems; the nested-entity spellings entered neither. The base
parse hit `resolveTrusted` on the first nested item, the parse collapsed, and the
engine wrapped it as «unreadable base file … the commit journal carries no recoverable
records» with the TRUST BOUNDARY refusal buried as the cause.

THE FIX (the named-closure trust): when the application NAMES a class through the
public API, the class and the entity types REACHABLE through its persisted fields
(the collection/map element types included; the `@XdStorageParentObject` back-links
make the graph mutual and terminate on the visited set) become trusted — the app
vouches for its own object graph. The hook sits INSIDE the metadata build
(`XdStorageClassMetadataRegistry.getClassInfo`), which the resource construction
fetches BEFORE any base parse — the closure is trusted by the time a record's nested
spelling resolves (the order proven by construction: `createResource(resourceId,
clInfo)`). Pinned by `XdStorageTrustBoundaryNestedGraphPinTest` ×3 (the strict serve
without the declaration — red-before 2026-12-04; the gate STAYS: the injected
`com.attacker.Evil` still refuses, named; the mutual graph walks cycle-safe), plus
the existing `XdStorageTrustBoundaryPinTest` ×2 stay green (the gate unweakened).
The declaration flow (`addTrustedClasses`) remains the documented path for the
shapes the static closure cannot see (the polymorphic subtrees: the records carrying
a SUBCLASS spelling the named class's fields never mention — declare it, or the
foreign allowance).

### FINDING #2 — verify reports COMMIT JOURNAL TORN on a healthy folder (COMMITMARK) — FIXED

Every folder REOPENED after a clean shutdown verified WARNINGS (exit 1) with
«COMMIT JOURNAL TORN: tx-commit.yaml ends in an unterminated commit block». THE
MECHANICS: the write session appended the markers (the sentinel-terminated blocks);
the clean shutdown folded the per-resource journals away; the NEXT open's
`compactCommitJournal` — firing LAZILY at the first resource USE (the bare open +
shutdown does NOT compact — pinned by the probe) — found no resource journal
retaining any serial → dropped EVERY entry → rewrote tx-commit.yaml to **0 bytes** —
the DESIGNED `createEmpty` shape. The verifier's sentinel check did not accept the
empty form.

THE FIX: the verifier distinguishes the CONTENTLESS journal (the retained-nothing
state — nothing committed, or the compaction dropped everything after a clean
shutdown; the recovery reads it as no markers) from a journal WITH content whose
last block lacks the sentinel (the interrupted-marker semantics — STILL torn). The
`endsWithSentinel` helper became `lastNonBlankLine` (the last non-blank line, null
when contentless). The compaction contract is KEPT unchanged (the file still lands
at 0 bytes — pinned). Pinned by `XdStorageCommitJournalEmptyVerifyPinTest` ×2 (the
reopened folder verifies OK — red-before 2026-12-04; the forms: 0-byte and blank =
OK, the unterminated block = torn).

### FINDING #3 — the self-typed AutoSave collection broke the save — FIXED (the root CORRECTED)

Writing an entity whose `@XdStorageAutoSave` collection carries the entity's OWN type
(`TbNestedNode { List<TbNestedNode> children }`) failed LOUDLY at the write. THE FILED
STORY WAS WRONG ABOUT THE ROOT: «the on-demand wrapper generator recursed into the
self-typed field» — the codegen was the VICTIM, not the cause. THE REAL ROOT (the
2026-12-04 fix session, the probe stack): the FK engine's parent-reference lookup
(`findParentReference`) matched ANY field whose info's `valueClass` equals the parent
class — for a CONTAINER that is the ELEMENT type — so the self-typed COLLECTION went
down the parent-reference path: the id-field read answered «object is not an instance
of declaring class», and on the null-parent-id branch the raw ArrayList was fed into
the observable-wrapper generation (`getObservableWrapper`) which emitted the wrapper
for the RAW `java.util.ArrayList` (the generic `E` unresolved — the uncompilable
source, the compile-diagnostics exception).

THE BUG CLASS IS WIDER than the self-typed shape: any child with a
collection-of-parent field and no direct back-link hit the same crash.

THE FIX (2026-12-04): (1) `findParentReference` — a parent reference is a DIRECT
object reference: both filters skip the collection/map/array shapes
(`isDirectReference`); (2) the defense in depth: `XdStorageObserverService
.getObservableWrapper` refuses a container input loudly, naming the class and the
contract. Pinned by `XdStorageSelfTypedCollectionSavePinTest` ×2 (red-before proven TWICE: the
probe stack AND the committed pins run red on the surgically reverted tree — the
save throws the uncompilable ArrayList-wrapper exception, the container pin fails
on the message contract; fixed: the graph saves and serves through the strict
reopen, the container wrap refuses loudly, named).
## The deviations from the plan (the honest ledger)

- Phase 4's verify = exit 0 STRICT after the finding-#2 fix (the false TORN
  warning is gone; a warning here is now a regression — the assert was flipped from
  the «accept 1» of the interim state).
- Phase 4's recipe/backup/schema-diff asserts use `|| true` capture — the CLI
  findings-exit (1) is legal in general; the REAL asserts follow (the backup
  reopens and counts; the schema-diff compares).
- Phase 5's stale-wrapper check: `touch` cannot flip the SHAPE-digest fingerprint —
  the check makes a REAL shape change (a new public getter) in a SCRATCH copy
  (the repo fixture stays untouched; the script re-runs) and asserts «1 entity
  rewritten».
- Phase 5's trust gate: the three-posture shape AFTER the finding-#1 fix — the bare
  strict posture SERVES the app's own nested folder (the named-closure trust; the
  red-before 2026-12-04 refused naming entities.XdPlanet), the declaration flow
  still works (idempotent), the injected foreign class refuses loudly, naming it.
  The injected spelling = `com.attacker.Evil` replacing `entities.XdGalaxy` (the
  plan's `io.github.xdstorage.entities.XdGalaxy` spelling matched nothing — the
  agent's own package is `entities`).
- Phase 5's read-only-on-live-folder check (the plan's third adverse item) is NOT in
  the script: the inspect/verify/export-json/recipe commands already open
  read-only by construction (the agent-line's lock-free contract — the no-file-touched
  pin in XdStorageAgentSurfacePinTest proves the folder byte-identical after the
  inspection); the script runs them against the closed folder where the lock question
  does not arise.

## The session ledger (2026-12-04)

- The script's own traps: `set -euo pipefail` kills the script on the CLI's legal
  findings-exit (1) — every findings-capable CLI call captured with
  `VAR=$(... || true)` or `|| VAR=$?`; the phase-5a recompile needs the scratch
  classes on `-cp` (the sibling XdMoon resolves from the classes, not the sources).
- THE STALE-SHADE TRAP: `mvn -f tools/pom.xml package` without `clean` silently kept
  a STALE shaded jar — the shade plugin's incremental check misses a DEPENDENCY
  content change (the engine reinstalled fresh; the jar kept the Nov-22 classes).
  The script now runs `clean package` and carries no `| tail -1` pipes (a pipe hides
  the build's exit code from `set -e` — the install failure would have gone
  unnoticed).
- The pins' own trap: the trust fixtures MUST live outside the
  `io.github.xdstorage.*` package prefix — inside it every class is engine-owned
  (always resolvable) and the gate never fires (the first pin draft was vacuous for
  exactly this reason; the fixtures moved to `tbfixtures`).
- The volume: VOL=small (3×40×12 = 1,440 moons) and VOL=large (6×80×20 = 9,600
  moons) both green end-to-end after the fixes, including the backup reopen and the
  schema-diff.

## References

- Task 08 (GenerateWrappers: the usage, the fingerprint, «compiled over on a JDK»),
  the quickstart's run-on-jre.sh (the script precedent).
- Tasks 16/18/56 (the CLI surface + the shaded jar), 37 (the trust gate), 40 (the
  line-safe strings the Moon compositions exercise), 52 (the self-contained backup).
- The maintainer's scenario (2026-12-03): «создаётся хранилище → данные о вселенной →
  агент генерирует обёртки и работает с тулзой, сам собирая утилиты».
