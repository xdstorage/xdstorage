# XdStorage — the role recipes (the compiled working patterns, 2026-10 → 2026-12)

The distillation of the 2.1.x–2.2.0 engagement: how each role on this project runs
its work. Every recipe below was exercised by real rounds — the traps are the ones
we actually hit. The shared protocol first; then one section per role.

## The shared protocol (every role, every round)

1. **The state survey first**: `git fetch origin --prune` → `git branch --show-current`
   → `git log --oneline -8` → the uncommitted-float check (the float survives every
   branch switch silently — it has cost a session its work).
2. **The branch discipline**: a branch per round; a commit per task; **push is never
   ours** — the maintainer pushes and merges (the stacks merge in order).
3. **The task files are the memory**: every round = a task file (title / labels /
   status / summary / why / scope / out-of-scope / acceptance / estimate /
   references); statuses flip WITH evidence; **the README index row is wired at the
   filing** (the index-gap pattern hit 66/67/20 — the file existed, the row didn't).
4. **The IPO bar**: once the maintainer says «делаем», the fix is full — no
   workaround-instead-of-fix options; red-before pins → the fix → the gates ×3.
5. **The evidence**: dated dirs under `docs/perf/<name>-<date>/`; every claim cites
   file:line or an evidence dir; the honest numbers only (a stale number in a title
   can be the invalidated premise — check it before re-running a done task).
6. **The measurement rules** (when any number is produced): the arms foreground-only
   (the sandboxed background = the cgroup `-Xmx` OOM), no `mvn -q` (it swallows the
   grep verdicts), fresh-pairs-only comparisons, same-instrument-only columns.
7. **The commit hygiene**: `git branch --show-current` before the first commit; new
   files carry the Apache-2.0 header; CHANGELOG entries go under `[Unreleased]`
   under the CORRECT heading — never under a released section (the 2.1.3 incident,
   twice).

## R1 — the maintainer

**The word protocol.** The sessions bring an analysis with an options table and a
recommendation; your word («делаем» / the option number) launches the full
execution — no re-confirmation needed, the bar is «fully, no intermediate steps».

**The push/merge cadence.** The local stacks accumulate (the sessions never push);
your merge order = the branch order (the rebased lines arrive as new hashes —
re-verify branch/HEAD before assuming). The branch litter (the merged/rewritten
duplicates, the backups) is deleted on your call only — ask for the list, not the
deletion.

**The RC chain** (when the train is ready): `mvn javadoc:jar -Prelease` ON MAIN
first (main carries the javadoc debt the release branch fixed — run it before
cutting) → the writer deliverables → the deliberate-break proofs → cut
`release/2.2` → the RC tag → the observation window (the CI runs triaged via the
public API: `curl api.github.com/repos/.../actions/runs` — readable
unauthenticated; `gh` is not installed) → the final.

**The issue triage**: the landed-state check BEFORE the decision (the XPROC
pattern: 2/3 of the issue's scope was already delivered by other tasks; the
premise sentence was stale). The stale issue text gets a re-cut comment; the task
file carries the truth.

**The reviews you request**: expect a report with independent probe evidence, not
a fix (the review = report first; the fixes only on your word).

## R2 — the architect / planner session

**The survey → pool → filing → prompt.** Survey the state (the branches, the task
statuses, the README rows) → curate the pool as a priority table (the errors
before the performance, the P0s on top) → file the task (the shape above) → wire
the README row → package the prompt.

**The prompt shape** (self-contained — the executor has no context): the repo path
+ the skills to read; the CONTEXT paragraph (what just landed, why the task
exists); the preparation (the state check, the branch, «не пушить», commit per
task); the PHASES with the embedded traps (the blood-tested ones only); the gates
(the red-before, the suite ×3); the FINAL report shape. A decision tree goes INTO
the prompt (the probe-first gates, the stop-points = «the maintainer's word»).

**The review recipe**: independent mechanical probes — the verbatim check (the
guide snippets vs the runner), the API-existence greps, MY OWN suite run against
the claimed gate, the run/jobs API read. The verdict table per claim; the findings
numbered (F1…) with the severity; the acceptance or the findings.

**The post-landing check**: the index rows wired; the CHANGELOG placement; the
cross-links; the stale rows of the NEIGHBOR tasks (the rounds invalidate each
other's wording — the 72 session caught 58's stale torn-tree story).

## R3 — the engine developer session

**The fix round**: reproduce on the current tree (the stale-build findings are
real — the prototype's BUG-1 was already fixed) → the red-before pin ported INTO
the suite → the minimal fix → the full suite ×3 → the disposition in the task
file → the CHANGELOG entry. One finding = one commit.

**The hard-flow discipline**: the wall ledger (every defeated approach recorded —
the 62 reset wall: six approaches × four semantic layers = the map that made the
later round land); the revert rule (the unlandable fix reverts, the pins stay as
the CONTRACT pins — the current behavior is also worth pinning); the probe files
NEVER named `*Test` unless they must run in surefire.

**The traps that bit us**: no edits while a suite runs; the iterator ops on the
monitored lists are RAW mutations (NODESNAP — the monitor at every mutation site +
the cloner); the class-cache record states survive a committed delete (SHUTCKPT);
the exception-surface contract (78: the operations throw ONLY
`XdStorageException`, commit/rollback ONLY `XdStorageRuntimeException`, the
collections never null); the tombstone blocks a same-id save in one tx; nested
entities + a collection field = the wrapper codegen failure; never pin the
reflection field order.

**The closing proof**: the engine fix + the CONSUMER restored (the TMEFIX pattern:
the example took its search indexes back and ran its flows green; the leak probe
for the memory rounds — the retention number lives in the task file, the heap-
delta assertions are banned as flakes by construction).

## R4 — the test engineer session

**The pin design**: the pin must drive the DEFECT's path (NODESNAP: the ascending
inserts took the monitored tail append and HID the defect — the descending
payloads exposed it); red-before is PROVEN (the surgical revert or the honest red
run — «all finds closed by tests?» was answered by reverting one fix and showing
the pins red); the identity/structure pins over any heap-delta assertion (the
flake by construction); the retention reality = the probe number in the task file.

**The coverage matrix**: the grid (types × criteria × policies × lifecycle ×
MVCC × compat) with the parity assertion per cell — count == find.size ==
brute-force; the property tests (jqwik, the seed model: every case = a pure
function of the seed, jqwik shrinks) for the invariants the cells can miss; the
portability contract in the sources (refuses `path.toString().contains("/")`;
the Windows semantics emulated at home — `File.setWritable(false)` is always
false for directories there).

## R5 — the performance engineer session

**The probe-first gate**: no optimization before the attribution says the target
is worth it (NODEBIN: the in-node compare = 0.00–0.86% → the idea archived with
the numbers; the probe surfaced the REAL leaves instead — the probe never returns
empty). <5% = done-negative with the numbers; ≥10% = the design opens.

**The measurement discipline**: one variable per A/B; one scenario per JVM; the
JFR-attach needs the burn control (the startup recording safepoint-starves on the
engine loops — asprof ctimer is the working instrument on this box); the manifest
records the machine (CPU/RAM/SSD), the pinned JDK, the loadavg window.

**The claims discipline**: every recorded claim carries its round + evidence dir;
the re-statement table = the recorded delta + the fresh absolute + the verdict
(CONSISTENT / MOVED / superseded); a regression vs the recorded numbers = STOP and
triage, not a quiet row. The docs: before/after in EVERY table, the growth story
leads, the historical never self-declares current.

## R6 — the technical writer session

**The sweep-first**: read ALL the task files + the docs estate → the inventory +
THE DRIFT LIST (the stale numbers, the invalidated today-shape notes, the dead
links) BEFORE the first edit.

**The ledgers**: the fixes ledger and the features ledger, each cross-checked
task-file ↔ CHANGELOG ↔ the announcement — NEVER trust the CHANGELOG as complete
(the 62/63r2 holes; the whole Changed-block once landed under a RELEASED section).

**The bars**: every number cites its evidence dir; before/after in every table;
the growth multipliers lead the page; the examples run IN THE SUITE and the guide
quotes them verbatim (the mechanical check, not the claim); the honest floors
stated as floors; the self-authored labeling (the honesty sweep).

## R7 — the agent-application developer (the consumer)

**The adoption recipe**: the quickstart → the build-time wrappers (the codegen
Maven plugin; JRE/read-only-dir safe) → the trust (`trustedClasses` for the
foreign classes) → the CLI for the operations (one jar, nine subcommands, the exit
contract 0/1/2/3, `--json`) → the exception contract (`catch XdStorageException`
for the operations, `XdStorageRuntimeException` for commit/rollback; the
collection loads return empty, never null) → the N-agent topology (ONE writer + N
lock-free CLI inspectors; the second writer refuses with the holder pid) → the
backup via `backupTo`/`backup` (the closed-folder copy stands on its own).

**The findings protocol** (the task-manager precedent): build on the real engine;
every engine finding = a precise shape + a reproducer + the observation-vs-rule
honesty; FILE them for the engine owner, do not fix the engine in the app's
branch; the app's workarounds documented with their price (the scan-instead-of-
index example).

**The search contract** (the pinned semantics): EQUALS/IN serve both the enum
constant and the name form; the range bounds refuse loudly on enums; the mixed-
content tree walks the string order; the torn search tree self-heals at the first
find; the MVCC posture = READ COMMITTED (count after the writers settle).

## The pointers

- The per-round detail: `docs/tasks/2.2.0/*.md`, `docs/tasks/2.3.0/*.md`, the
  perf evidence `docs/perf/<round>-<date>/`.
- The skills: `.agents/skills/dbms-developer` (the engine discipline), 
  `junit-tester` (the pin craft), `java-profiler` (the measurement), 
  `architect-analysis` (the state analysis).
- The guides: EMBEDDING (the adoption), GUIDE (the API), AGENTS-GUIDE (the
  agents), SEARCH-GUIDE (the search semantics), BENCHMARKS (the current numbers)
  + BENCHMARKS-HISTORY (everything historical), DECISION-GUIDE, MASTER-PLAN.
