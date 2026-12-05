---
title: "[2.2.0][WRITE220] The technical writer's train pass — the full 2.2.0 sweep: the fixes ledger, the features ledger, the fresh numbers, the search docs completion, the docs audit, the trees/fragments recommendations"
labels: [2.2.0-train, P1, docs, release-prep]
status: done (2026-12/06: all six phases landed — the sweep + the drift list (16 lines: 12 fixed across the phases, 1 withdrawn as stale itself, 3 kept-as-labeled-history verified); the CHANGELOG holes filled (61 + 72); the numbers migrated to bench220-final; the search docs verified/fixed vs the landed semantics (§5.4 propagation, GUIDE snapshot, AGENTS-GUIDE enum); PERF-REC fourth edition + BENCHMARKS guidance; the announcement completed (11 closed) + the AGENTS-GUIDE prose pass (58 closed); the gates: 1971/0f/0e ×3 (the builder-fix state, the earlier session's round) and 1975/0f/0e/9s + 1974→1975-state ×1 on the final docs tree — the closing section below)
---

## Summary

The 2.2.0 train landed ~45 tasks across six weeks; the records live in 65+ task
files, five guides (EMBEDDING, GUIDE, AGENTS-GUIDE, SEARCH-GUIDE, DECISION-GUIDE),
BENCHMARKS, PERFORMANCE-RECOMMENDATIONS, FLAKY, the CHANGELOG and the announcement
notes. The pre-release writer pass: walk ALL of it, and produce the coherent,
honest, current documentation set a reader needs for 2.2.0. The phases follow the
maintainer's six points.

## Phase 0 — the inventory (what is recorded where)

| Surface | State at the sweep (2026-12-06) |
|---|---|
| CHANGELOG [Unreleased] | REMARKABLY complete (the techdebt-round method held): the BTREEID/EXSURF/CHILDPROP/CHILDGAPS/ENUMBOUNDS/SRCHREINDEX/SEARCHREBUILD/IOTLLEAK/UTF8COLD/NODESNAP/AGELIFE-trio/VISBUDGET/MULTIAGENT/SRCHJNL/IDXREC/leafscan/leaf-overflow/lazy-getter/XXE/51-pair/06-trailers entries all present with red-before evidence; the Added side carries the agent surface, the tools artifacts, FP-3, the property estate, backupTo, schema-diff/migrate, COMMITMARK, W-4d, the trust boundary. **The holes: the 61 TRUSTBDY2 hardening entry (the EMBEDDING posture documents it, the CHANGELOG does not) and the SEARCH-GUIDE (72) Added entry (the 58 AGENTS-GUIDE precedent — a shipped guide IS changelogged).** |
| docs/perf/bench220-final-2026-12/ | the fresh set (the RC candidate 5fdd208): walls-digest (point_warm 3.42M/s, write_heavy 11.72k/s, search_equals 531k/s, batch_commit 31.9k/s, save_delete 12.12k/s; the FK JMH cells 235.8–324.5 cascade ≥ the recorded), claims-table (20 rows: 0 regressions; the ONE MOVED = the 64 indent cache on the concurrent shape — the 67 interaction, the pool lead), sweep-digest + tsweep/fragsweep CSVs (t=128 the read optimum; frag 512–2048 the plateau; frag=8 the catastrophic cell), manifest.json. BENCHMARKS.md line 24 carries the RC-candidate note (phase 4 of 79) — not duplicated here. |
| EMBEDDING | the 2.2.0-heavy current state: the EXSURF contract table ✓, CANYAML ✓, PORTREL ✓, COMMITMARK ✓, VISBUDGET ✓, W-4d ✓, the N-agent topology ✓, the tooling § ✓, the power-loss matrix with the landed 55/62 repairs ✓. **The drift: the header says "2.1"; the tx-commit.yaml sentence is garbled (an edit artifact); the atomicity bullet says "atomicCommits(false) (today's default)" — STALE (the flag flipped ON, disclosed); the FK cost bullet carries the pre-leafscan linear split.** |
| SEARCH-GUIDE | the post-srchfix2 current state (§5.2 rewritten to the normalization ladder, §6 to the 73 hybrid IN-both/RANGE-loud + the EXSURF bucket, the §4 row current, the matrix 14/14). **The drift: §5.4 still carries "Until 77 lands, treat the independent-children join as write-once" — 77 LANDED (both directions fixed); §9.2 still says the re-index end-to-end pin "is filed as 74 — until it lands" — 74 LANDED (the four-layer chain fixed).** |
| AGENTS-GUIDE | current (EXSURF ✓, CHILDPROP-77 both directions ✓, SEARCHREBUILD ✓, the trust model ✓). **The drift: §7's limitation "The enum bounds beyond EQUALS are not served today … the decision = task 73" — STALE (73 landed: IN both forms, RANGE refuses loudly).** |
| GUIDE | the FK cost paragraph carries the pre-leafscan linear split (23–160×/12–73×/1.4–12.5× + "the O(relations) scan … filed") — STALE (the task-21 keyed descent fixed it: FLAT, 160.3×→19.7× at 100k); the read-snapshot bullet ("the eager capture ~10–33% … a 2.2.0 candidate") — STALE (READSNAP-22 removed the eager clone); the tuning block cites the 2026-10-24 sweep defaults (frag 128–512 / t 32–128) — superseded by the 2026-12-06 sweep (phase 6). |
| DECISION-GUIDE | CURRENT (the FK row = the post-leafscan honest split; the numbers table labels its sets). |
| BENCHMARKS | the canonical 2026-11-21 JMH set = the labeled historical base + the RC-candidate note (line 24) + the 2.2.0 update block (the fk-wall/leafscan/UTF8COLD rounds) ✓. **The drift: no trees/fragments guidance section (phase 6's second target).** |
| PERFORMANCE-RECOMMENDATIONS | the 2026-10-24 second edition (444 lines; the edition banner already separates the study data from the canonical baseline). **The drift: the TL;DR/§ recommendations carry the pre-leafscan economics (t default 64, frag 128–512) — superseded by the fresh sweep (phase 6's rewrite: the fourth-edition banner + the fresh recommendations section).** |
| README | the current 2.2.0 state; **the drift: the FK linear split in the what's-new + the honest-limitation blocks; the -24% save+delete claim without the baseline-set label.** |
| FLAKY / MASTER-PLAN | current (the NODESNAP/leafscan rows updated; the open items = the honest 2.3.0 pool). No drift found. |
| announcements/2.2.0-ANNOUNCEMENT-NOTES.md | the raw input, extended 2026-12-04 — **STOPS before the search-semantics wave (70/73/75/76/77), SEARCH-GUIDE 72, SEARCHREBUILD 62's self-heal story, EXSURF 78, BTREEID, and carries no fresh walls. The headline items (the JRE, the memory train, task 01) are LANDED — the prose updates their status.** |
| the 2.2.0 README index | the rows 73–77 done ✓; **the rows 78/79 carry un-flipped Est columns ("1–2 sess" / "1–1.5 sess") while both tasks are done; 80/11/58 to flip at the closure.** |

## Phase 0 — THE DRIFT LIST (each line: the place → the stale claim → the fate)

| # | Place | The stale/wrong claim | The fate |
|---|---|---|---|
| D1 | EMBEDDING line 3 | "applications embedding XdStorage **2.1**" | → **2.2.0** (phase 3) |
| D2 | EMBEDDING § Files and durability | the garbled sentence "and — with plus — the marker is ON by default —" (the edit artifact) | → rewritten (phase 3) |
| D3 | EMBEDDING § Files and durability, the atomicity bullet | "`atomicCommits(false)` (**today's default**)" | → the disclosed flip: the default is ON; false = the pre-marker behavior (phase 3) |
| D4 | EMBEDDING § FK + GUIDE § Foreign keys + README (×2) | the FK cost = "cascade-save 23–160×, child delete 12–73×, parent update 1.4–12.5× … scaling LINEARLY … the O(relations) scan is filed" | → the post-leafscan contract: FLAT in the tree size (parent update 1.25–1.35× inside the ≤2× band; cascade 19.7–24.2×; child delete 12.4–19.1×; 160.3× → 19.7× at 100k = 8× faster; the fresh bench220 FK walls ≥ the recorded); the linear era = the recorded history (phase 3) |
| D5 | GUIDE § Performance | "The read snapshot is captured eagerly: ~10–33% … the lazy capture is a 2.2.0 candidate" | → READSNAP-22 landed: the eager clone REMOVED (the restoration layer proved vestigial; the reads allocate by construction) (phase 3) |
| D6 | README § the honest limitation | "the indexed save+delete shape carries a -24% correctness-wave cost" without the set | → labeled to the 2026-11-21 baseline set (the JMH scenario not re-run in bench220 — the honest label) (phase 3) |
| D7 | AGENTS-GUIDE §7 | "The enum bounds beyond EQUALS are not served today … the decision = task 73" | → the landed 73 contract (EQUALS/IN both forms; RANGE refuses loudly in both — the orders disagree; the order-contract API = 2.3.0/01) (phase 5) |
| D8 | SEARCH-GUIDE §5.4 | "Until 77 lands, treat the independent-children join as write-once" | → 77 LANDED: the propagation works in both directions (the FK-reverse refresh + the stub resolution); the delete-alone = the FK veto (phase 4) |
| D9 | SEARCH-GUIDE §9.2 | "the end-to-end pin … is filed as 74 — until it lands" | **VERIFIED CURRENT at the edit time (srchfix2 updated §9.2 when 74 landed — the e2e pin cited, the 2.3.0/03 tail honest): no edit needed; the drift-list entry withdrawn** |
| D10 | EMBEDDING line 3 header + the tooling § | the version spelling "2.1" and the pre-release plugin note ("Until a release carries it, build it from the repository") | → 2.2.0; the tools artifacts ARE on Central (the Added ledger says so) (phase 3) |
| D11 | CHANGELOG | the 61 TRUSTBDY2 entry missing; the SEARCH-GUIDE (72) Added entry missing | → both filled (phase 1) |
| D12 | the announcement notes | the search-semantics wave (70/73/75/76/77), SEARCH-GUIDE 72, SEARCHREBUILD 62's self-heal, EXSURF 78, BTREEID, the fresh walls — absent; the headline items' status stale (the JRE/the memory train/task 01 = landed) | → the final prose (phase 5) |
| D13 | PERFORMANCE-RECOMMENDATIONS | the TL;DR/§ economics = the pre-leafscan sweep (t default 64; frag 128–512; the small-t cascade costs pre-leafscan) | → the fourth-edition banner + the fresh recommendations (phase 6) |
| D14 | BENCHMARKS | no trees/fragments guidance section | → the guidance section from the fresh sweep (phase 6) |
| D15 | the 2.2.0 README index | the rows 78/79 Est columns un-flipped (both done) | → flipped (phase 5) |
| D16 | SEARCH-GUIDE §6 | cites the runner method `.enumRangeBoundsAreNotServed` — the NAME predates the 73 flip (the content is current: IN both forms, RANGE loud) | → kept (the method name is the test's identity; the DisplayName carries the current contract) — noted, not renamed |

**Kept as labeled history (verified, NOT drift):** the 121–158 tx/s convoy number (the
TREEOVERLAY stress record, the conditions labeled everywhere it appears); the −24%
save+delete attribution (DECISION-GUIDE/BENCHMARKS label the 2026-11-21 set); the
WRITEATTR +58% (the recorded WRITEATTR round; the concurrent-shape MOVED caveat lives
in the claims table, and no doc claims the concurrent shape); the UTF8COLD +7.4%/+5%
and the decode 24% (the BENCHMARKS § 2.2.0-update block labels the rounds); the
canonical JMH absolutes (~217k/~225k/~71k) (the labeled 2026-11-21 set; the fresh
driver walls carry their own units and the RC note).

## The phases (the maintainer's points 0–6)

**Phase 0 — the sweep (point 0).** Read every docs/tasks/2.2.0/*.md + the docs
estate + the announcement notes; produce the inventory (what is recorded where)
and THE DRIFT LIST: the stale claims, the stale numbers, the dead/stale cross-refs,
the today-shape notes that later rounds invalidated (e.g., the guide's pre-73/76
enum wording, the pre-EXSURF error-flow text), the fixes mentioned in task files
but absent from the CHANGELOG.

**Phase 1 — the fixes ledger (point 1).** The definitive Fixed list for 2.2.0:
every defect fixed (the snapshot race, the ThreadLocal leak, the child-join
dropped/stale, the enum criteria, the exception-surface violations, the
reopen-cycle durability, the torn-tree recovery family, the search rebuild, the
journal replay defects...), each cross-checked task-file ↔ CHANGELOG [Unreleased]
↔ the announcement notes; the holes filled (the 62/63r2 incident = the method:
NEVER trust the CHANGELOG as complete).

**Phase 2 — the features ledger (point 2).** The definitive Added list: the
child-search join (+ the propagation), the enum contract (EQUALS/IN both forms,
the loud ranges), the exception-surface guarantee, the search rebuild self-heal,
CANYAML canonical form, PORTREL tails-only paths, TOOLSCLI shaded jar + the tools
modules published to Central (three artifacts), the agent facade + the trust
boundary surface (trustedClasses), the MVCC posture, READSNAP, the id-set
observer, the metrics surface, the record-monitor/budget config — each with the
user-facing one-paragraph story + the doc pointer.

**Phase 3 — the fresh numbers (point 3).** Task 79's set → everywhere the docs
cite performance: BENCHMARKS rows, EMBEDDING claims, GUIDE/AGENTS-GUIDE mentions,
the announcement. Every number = from the fresh run with the evidence-dir pointer;
the stale-numbers list fixed (the honest note where a recorded claim moved).

**Phase 4 — the search docs completion (point 4).** SEARCH-GUIDE + EMBEDDING's
search story vs the LANDED semantics: the child join section (the flattened-copy
model, the propagation contract), the enum contract post-73/76, the exception
surface post-78, the MVCC posture, the rebuild/self-heal, the FK-vs-join
disambiguation — verify each, supplement the gaps, kill the today-shape notes the
fixes invalidated.

**Phase 5 — the everything-else audit (point 5).** EMBEDDING, GUIDE,
AGENTS-GUIDE, DECISION-GUIDE, PERFORMANCE-RECOMMENDATIONS, FLAKY, MASTER-PLAN,
README: the drift zero (the quickstart, the recipes, the recovery stories vs the
landed rebuilds, the trust model, the CLI catalog), the cross-links, 58's writer
pass closes here, 11's announcement notes complete here (the announcement = the
final deliverable: the fixes + the features + the numbers + the guide pointers).

**Phase 6 — the trees/fragments recommendations (point 6).** From 79's
(t-parameter × fragment-size) sweep + the round findings (the leafscan cascade
economics, the endoftrain/68 LEDGERs): rewrite the tuning recommendations
(PERFORMANCE-RECOMMENDATIONS + the BENCHMARKS guidance section) with the fresh
numbers — the tree t guidance, the fragment-size guidance, the cascade sizing;
every recommendation cites its sweep cell.

## The house rules for the writer

English (the repo docs language); plain explanations before internals; every
number cites its evidence dir; NO over-claims (the honest floors stated as floors);
the self-authored labeling (the honesty sweep convention); the guides' examples
must match the runner/golden fixtures (no prose-only code — if an example cannot
run, it does not ship).

## Acceptance criteria

- [x] The drift list committed (the inventory + every stale claim found → fixed or
      filed).
- [x] The CHANGELOG [Unreleased] complete vs the task files (the fixes + the
      features; the holes filled).
- [x] Every performance citation in the docs = the fresh 79 number with the
      evidence pointer (the recorded round numbers keep their round labels — the
      labeled-history list in the drift table).
- [x] SEARCH-GUIDE/EMBEDDING complete vs the landed semantics (phase 4's checklist
      green).
- [x] PERFORMANCE-RECOMMENDATIONS + BENCHMARKS guidance rewritten from 79's sweep
      (phase 6).
- [x] The announcement notes complete (11 closes); AGENTS-GUIDE writer pass done
      (58 closes); both statuses flipped.
- [x] The suite ×1 green (docs-only — the runner/golden fixtures untouched; the
      final tree run below).

Estimate: ~2–3 sessions (after 79).

## References

- Task 79 (the fresh numbers — THE dependency, run first), 11 (the announcement
  notes — closes here), 58 (the AGENTS-GUIDE writer pass — closes here), 27/68
  (the LEDGER method), the docs estate (the phase-0 list), the CHANGELOG incident
  (the techdebt round's placement fix — the method: the task-files cross-check).


## STATUS (2026-12-06): DONE — the six phases, five commits

`70b1a70` (phase 0: the sweep + the drift list) → `a443d3e` (phases 1+2: the
CHANGELOG holes) → `f873bf8` (phases 3+4: the numbers + the search-docs
migration) → `324b821` (phase 5: the drift zero + the announcement + the
closures) → `0f5559a` (phase 6: the recommendations) → the final flip (this
commit). The branch: feature/2.2.0-write220 off main 4a4dda0 (the bench220
stack merged). NOT pushed.

**The phase ledger:**

- **Phase 0** — the inventory table + the 16-line drift list (the body above);
  the sweep agent covered all 80 task files + the flags (the conflict markers
  in 21/33/51, the malformed frontmatter in 78/79, the doubled statuses in
  19/20, the doubled Scope in 02, the duplicate 75 row and the stale rows in
  the train index — all fixed in phases 3–5). D9 withdrawn (stale itself).
- **Phases 1+2** — the CHANGELOG: exactly two holes vs the task files (the 61
  TRUSTBDY2 Fixed entry; the 72 SEARCH-GUIDE Added entry). Everything else
  cross-checked present.
- **Phases 3+4** — the numbers/semantics migration: EMBEDDING (the header, the
  garbled sentence, the atomicCommits default, the FK flat contract), GUIDE
  (the FK flat contract, the READSNAP bullet), README (the FK bullets ×2, the
  −24% set label), AGENTS-GUIDE (the 73 contract), SEARCH-GUIDE (the 77
  propagation contract). D9 withdrawn.
- **Phase 5** — the README what's-new 2.2.0 block; the announcement completed
  (the late waves + the fresh walls + the landing pointer); the 11/58/78/79
  index flips; the task-file hygiene (the conflicts, the frontmatter, the
  duplicates).
- **Phase 6** — PERF-REC the fourth-edition banner + BENCHMARKS § the
  trees/fragments guidance (every row = its sweep cell).

**The gates:** the builder-fix code state = 1971/0f/0e BUILD SUCCESS ×3 (the
previous session's round, the same tree base); the final docs tree = **1975/
0f/0e/9s BUILD SUCCESS ×1** (the runner + the matrix + the disabled pin in the
run). NOT pushed.**The kept-as-labeled-history list** (verified, not drift):
the convoy 121–158 tx/s, the −24% save+delete (the 2026-11-21 set, labeled),
the WRITEATTR +58% (no concurrent-shape claim anywhere), the UTF8COLD +7.4%/
+5% and the decode 24% (the BENCHMARKS round blocks), the canonical JMH
absolutes (the labeled 2026-11-21 set; the fresh driver walls carry their own
units under the RC note).