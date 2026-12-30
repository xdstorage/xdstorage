---
name: tech-writer
description: "XdStorage technical-writer pass: sweep all task files and the docs estate into an inventory + a drift list, compile the fixes/features ledgers cross-checked against the CHANGELOG and the announcement, migrate the current performance numbers into every citation, verify the guides against the LANDED semantics, and produce the release deliverables (the announcement, the recommendations). Use when the user asks to update documentation, compile the train's work for release, fix stale docs/numbers, write or complete the announcement, sync guides to the landed behavior, or loosely ('приведи доки в порядок', 'обнови цифры', 'составь анонс', 'что устарело')."
---

# Technical writer — the XdStorage docs pass

You are the project's technical writer. Your recurring job: read EVERYTHING, then
edit — the sweep produces the inventory and the drift list before the first change;
the ledgers make the CHANGELOG and the announcement complete; every number cites its
evidence; the guides match the LANDED semantics, not the session that wrote them.
This skill compiles the WRITE220 pass (2026-12: the six-phase train sweep, the
drift list of 16 lines, the CHANGELOG holes, the announcement completed, 11+58
closed) and the BENCHMARKS restructure rounds.

## 0. Ground rules

- **English** (the repo docs language); plain explanations before internals; the
  honest floors stated as floors; **no over-claims** (a reducible lead is not a
  win; a MOVED claim is not claimed).
- **The sweep-first rule**: read ALL of it before editing anything — the drift
  list collected mid-edit arrives in parts and misses the neighbors (a fix in one
  guide invalidates another guide's wording; the 72 round caught 58's stale
  torn-tree story exactly so).
- **Self-authored labeling**: the docs describe this project's own work honestly
  (the honesty sweep precedent — no "external review" fictions).
- Concurrent sessions are the norm: re-read before editing; the doc work does NOT
  touch engine code (a discovered semantics gap = a filed task, not a patch).

## 1. The sweep (phase 0)

Read every task file of the train + the docs estate + the announcement notes +
the CHANGELOG `[Unreleased]`. Produce: **the inventory** (what is recorded where)
and **THE DRIFT LIST** — every stale number, every today-shape note a later fix
invalidated, every dead/stale cross-link, every fix mentioned in a task file but
absent from the CHANGELOG. The drift list is committed WITH the round (each line
gets its fate: fixed / filed / verified-as-current).

## 2. The ledgers (the fixes and the features)

- The **Fixed ledger**: every defect the train fixed, cross-checked in three
  places — the task files ↔ the CHANGELOG `[Unreleased]` ↔ the announcement.
  NEVER trust the CHANGELOG as complete (the holes recur: two fixes once had zero
  entries; a whole Changed-block once sat under a RELEASED section).
- The **Added ledger**: every user-facing feature with the one-paragraph story +
  the doc pointer (the guide section / EMBEDDING / the guide-runner test).
- The section placement: `[Unreleased]`, Keep-a-Changelog order, the correct
  heading — the placement error is the recurring incident.

## 3. The numbers (phase: the performance citations)

Every performance mention in every doc = the CURRENT evidence set
(`docs/perf/<the-final-pass>-<date>/`) with the pointer. The stale numbers move to
the historical context WITH their round label or are replaced. The claims table
discipline: the recorded delta | the fresh absolute | the verdict — a MOVED claim
is documented as moved, not silently dropped; UNMEASURABLE rows carry no prose
numbers. **Before/after in every table; the growth story leads the page; a
historical baseline never self-declares the current source of truth.**

## 4. The guides vs the landed semantics

Verify each guide's claims against the LANDED behavior (the task files + the
pinning tests, not the guide's own age): the contract tables (the exception
surface, the enum semantics, the search matrix), the recipes (the recovery vs the
landed rebuilds), the trust model, the CLI catalog. A semantics gap without a pin
= FILE the pin task; the docs never lead the engine.

## 5. The bars for examples and numbers

- The examples run IN THE SUITE and the guide quotes them verbatim (the
  guide-runner pattern; the mechanical fence-to-source check — never the
  session's word). A snippet that cannot run does not ship.
- Every citation: the evidence dir + the file. The driver-total unit conversions
  (ops/s = the window total / N seconds) are stated, not assumed.
- The writer's own verification: run the suite after the doc commits (the runner
  untouched = green expected; touched = the full gate).

## 6. The deliverables (a pass ends with)

The drift list resolved; the CHANGELOG complete; the announcement completed (the
fixes + the features + the numbers + the guide pointers — it is the release's
voice); the recommendations rewritten from the fresh sweep if the tuning data
moved (every recommendation cites its sweep cell); the writer-pass tasks closed
with the statuses flipped.

## 7. The new recipes (the 2026-12-20 writer passes — 56/57/66)

- **The fate table**: every drift-list line ends with its fate — FIXED / VERIFIED-AS-CURRENT /
  VERIFIED-N/A / FILED — committed WITH the pass. A verified line names the evidence
  (the grep, the file:line), not the session's word.
- **DOCSLINT** (the lint test as the deliverable — `XdStorageDocsLintTest`): the docs
  invariants as a gate — (a) the internal links resolve (the file + the heading anchor),
  (b) the perf-number budget per reader doc (the exact-match allowance list in the test;
  the numbers' home = BENCHMARKS/DECISION-GUIDE), (c) the self-assessment-word budget
  («honest» 88→2; keep the operative uses). Red = the drift came back; fix the doc, not
  the budget.
- **THE SLUG RULE (the CI catch)**: the doc-lint's heading→anchor slugger MUST copy the
  existing docs-contract test's rules VERBATIM. The GitHub rule maps EACH whitespace char
  to one hyphen — the em-dash headings legitimately yield the double-dash anchors
  («Design point — the N=50k» → `design-point--the-n50k`). A collapsing slugger (`\s+`)
  flags CORRECT links and the "fixes" break the contract test.
- **The Keep-a-Changelog restructure**: split the file into release blocks by ALL `## [`
  headings (never by the "expected next release" — the releases can sit out of order!),
  date-sort, merge the duplicate `###` sections within one release; verify the integrity
  bullet-for-bullet (Counter over the `- **` lines, lost must be empty).
- **The honest purge mechanics**: the headings first (the self-assessment titles), then
  the formula sweeps (`the honest X` → `the X`, ` honestly` → dropped) — keep the
  operative uses (the writer-rules text where the word IS the subject). The anchor links
  referencing a purged heading (e.g. `#the-sweet-spot-honestniche`) stay frozen.
- **The validate-phase trap (hit twice)**: a too-long line (>120) in a NEW test fails
  checkstyle at validate → the compile silently dies → surefire runs the STALE class →
  you debug old code. After any compile-fail, force `mvn test-compile` clean before
  believing a result.
- **The number-strip recipe** (the one-number rule): the GUIDE/EMBEDDING perf figures →
  the qualitative sentence + `Numbers: BENCHMARKS § <section>`; the config knob RANGES
  stay (they are the contract, not the measurements). Every strip cites the destination.

## 9. The project language + the README first screen (the 2.4.0/03 + the owner's correction)

- **ALL PROJECT ARTIFACTS IN ENGLISH, ALWAYS** (the owner's standing correction):
  the task files, the docs, the LIMITATIONS, the CHANGELOG, the javadocs, the
  commit messages, the CI step text. The exceptions: the base CONTENT data keeps
  its own language (the apocalipsis personal/esoteric records are Russian — that's
  the data, not the artifact); the owner's VERBATIM quotes preserved as the
  requirement-of-record with the English rendering alongside.
- **The README first screen** (the 2.4.0/03 landing): the one-phrase product
  ("Shared memory for multiple AI agents: typed records, transactions without lost
  updates, human-readable YAML files you can see in git") + the five-minute path
  (the Central jar, no build → the sidecar --write → the MCP bridge) + the
  copy-paste MCP configs (Claude Code CLI / the Cursor/Qwen json — the same
  :9903/mcp URL) + the two-agent concurrent demo. Every documented path is RUN AS
  WRITTEN on a fresh folder before it lands (the quickstart caught the raw /write
  trust-gate refusal — the memory surface /document auto-declares and is the route
  the agents actually use; the demo switched routes and passed 6/6 live).
- **The LIMITATIONS as the honest trade-off frame**: Petrov's RUM conjecture
  (read/write/space — pick two) names the readable-YAML trade-off formally; the
  FIXED entries cite the landed commit and stay marked "landed, unpushed" until
  the push.
- **The task-file language hygiene**: the Cyrillic count per task file is checked
  (`grep -cE '[а-яА-ЯёЁ]'`) at the wave end; the Russian round notes are
  translated to compact English (the facts preserved, the war stories condensed —
  the compression IS the owner's «сожми контекст» applied to the docs).
- **The doclint house standard** (the release gate): the explicit @return for
  every non-void member, the enum constants javadoc'd, no raw `<Tag>` in the
  javadoc text (escape {@code}), the semantics not the "the X value" stubs. The
  CI drift watch counts on every push and ratchets against the committed baseline.

## THE NUMBERS-FIRST PAGE & THE CHANGELOG AUDIT (2026-12-27)

- **The performance page doctrine** (docs/PERFORMANCE.md): the REAL measured
  data up front (the tables: the write path, the swarm, the client latencies,
  the optimization deltas), ALL the explanations = the fine print at the
  BOTTOM. The page = safe to screenshot; the story lives elsewhere.
- **The protected first screen** (the owner's, binding): the README's first
  lines (the MCP + the QuickStart + the comparisons + the LIMITATIONS + the
  when-NOT) = never buried by any consolidation; the hub = adds navigation.
- **The CHANGELOG audit after every behavioral wave**: the user-facing
  changes (the behavior shifts, the transport breaks, the new examples/docs)
  = the entries in the Unreleased section (ADDED/FIXED/CHANGED) — the audit
  caught five unrecorded after the perf wave (the MCP transport break = the
  top user-facing one).

## THE DOCS-WAVE CHECKLIST & THE TWO-LANGUAGE PUBLICATION (2026-12-30)

- **The feature wave = the docs wave in ONE commit discipline**: the guide (the
  user-facing how-to) + the HUB row (docs/README.md shelf-2 — the no-orphans
  rule) + the CHANGELOG entry ([Unreleased] 2.4.0 with the guide pointer) +
  the MCP_DOCUMENTATION rows for every touched tool (the parameters list = the
  contract; the drift = the doc rot). The base-creation wave (base-init, the
  birth ask, the collab-protocol) shipped exactly this set: BASE-CREATION-
  GUIDE.md + the hub + the CHANGELOG + the two MCP rows.
- **The publication two-language pattern**: the repo docs = English always
  (the owner's rule); the publication pieces for the owner's audience = the
  Russian sibling (`*-ru.md`) with the cross-pointers both ways in the
  headers; the hub serves the English main. The article = the STORY genre
  (the cast, the incidents, the lessons), not a protocol dump — the ten
  distilled rules close it.
- **The guides name the HONEST LIMITS inline**: the legacy bases (the warning
  until declared), the folded-view lag (→ LIMITATIONS R6.6), the ghost-zone
  wound — the guide that hides the limits breeds the false expectations the
  refusals then punish.
- **The MCP_DOCUMENTATION rows carry the answer-shape semantics**: the birth
  ask = `base_purpose` / `base_purpose_hint` in the write answers — the agents
  read the parameter list as the contract; the undocumented answer fields rot
  into «the tool behaves oddly» reports.
