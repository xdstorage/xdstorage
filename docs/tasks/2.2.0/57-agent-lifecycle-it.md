---
title: "[2.2.0][AGELIFE] The agent-lifecycle local integration test: an agent builds the tools from source, authors a universe schema, fills the storage, generates the wrappers and drives the CLI"
labels: [2.2.0-train, P2, testing, docs]
status: open (2026-12-03: filed from the maintainer's scenario — «создаётся хранилище, пишутся данные о вселенной, агент генерирует обёртки и работает с тулзой, сам собирая утилиты»; the detailed walkthrough lives in the body)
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

- [ ] The script green end-to-end on a clean clone (the fresh-checkout run, not just
      the dev box).
- [ ] Every phase's assertion is a real check (the counts, the fingerprint, the JSON
      parse, the copy reopen) — not an exit-code-only pass.
- [ ] The stale-wrapper and trust-gate adverse checks behave as documented.
- [ ] EMBEDDING's walkthrough published; the script referenced from README's tooling
      mention.
- [ ] The full suite ×3 stays green (the script lives outside surefire).

Estimate: ~1–2 sessions (the script's classpath choreography is the fiddly half).

## References

- Task 08 (GenerateWrappers: the usage, the fingerprint, «compiled over on a JDK»),
  the quickstart's run-on-jre.sh (the script precedent).
- Tasks 16/18/56 (the CLI surface + the shaded jar), 37 (the trust gate), 40 (the
  line-safe strings the Moon compositions exercise), 52 (the self-contained backup).
- The maintainer's scenario (2026-12-03): «создаётся хранилище → данные о вселенной →
  агент генерирует обёртки и работает с тулзой, сам собирая утилиты».
