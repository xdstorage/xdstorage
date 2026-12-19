---
title: "[2.3.0][TW-PASS] The technical writer's 2.3.0 pass — the FTS wave sweep: the durability audit corrections, the 43-SIDEWALL revision (the wall = cascade+FK, not fsync), the B-tree ×5–7 marking, the ID-allocator contract, the new CLI tools, the EMBEDDING/GUIDE drift, the CHANGELOG holes, the coherent 2.3.0 documentation set"
labels: [2.3.0-train, P1, docs, release-prep]
status: done (2026-12-20, the writer pass ran to completion — see THE ACCEPTANCE; the residual simplification work = 57)

## Summary

The 2.3.0 FTS mega-round landed in ONE day what normally takes a week: the FTS
rewrite (v2.1+v3+phase-2), the ID-allocator fix, 54-FASTDURABLE, 53-MACHINEOBJ
(the QWEN round + the B-tree marking ×5–7), 31-IDXCONC (both legs), 51-READCOMMIT
(PROBED-REFUTED), the durability audit (5 contradictions, 1 withdrawn, 1 healed
live), the new CLI tools (import-data/fts-rebuild/mcp-ping), the rebase onto main
+ the dead-QWEN-API cleanup. The docs = updated incrementally per round (MODEL-GUIDE
§9.1, AGENT-ACCESS, SHELL-GUIDE, MCP_DOCUMENTATION, AGENTS-GUIDE, EMBEDDING,
BENCHMARKS, the tasks/README rows) — but NO coherence pass across them, and the
older docs (GUIDE, SEARCH-GUIDE, EXPERIENCE-*, EMBEDDING non-FTS paragraphs,
CHANGELOG) carry the pre-round drift. The writer walk = the 2.2.0/80 precedent.

## Phase 1 — THE DRIFT LIST (the stale claims vs the landed reality)

| # | Doc / spot | The stale claim | The landed truth | The severity |
|---|---|---|---|---|
| D1 | GUIDE: the FK cost paragraph | the pre-leafscan linear split (23–160×/12–73×/1.4–12.5×) | the task-21 keyed descent fixed it + the 53 machine-object = the cascade/FK skip ×5–7 further | HIGH |
| D2 | EMBEDDING §power-loss matrix | the durableWrites=OFF row may imply «the journals protect the power loss» | the audit CONTRADICTION 1: the journals = the same page cache, NO power-loss protection at the defaults; 54 = the JOURNAL mode (the opt-in barrier ~1 fsync/commit) | HIGH |
| D3 | EMBEDDING §id-blocks | «ids are not consecutive across processes» — no collision mention | the ID-allocator = the collision-aware head-scan (the import-shape bases self-heal); the gated write honors the passed id; the re-save of the same id = the first-committer-wins refusal (the change flow = update()) | HIGH |
| D4 | the durability map (id=25 base note) | the corrected power-loss line = in place ✓, but the LANDED/OPEN sections pre-date 54 (the JOURNAL mode missing) | + 54-FASTDURABLE to the LANDED section | MED |
| D5 | SEARCH-GUIDE / GUIDE | «the full-text search → Lucene» niche line (the README updated ✓, the guides — check) | the README niche line updated ✓; the SEARCH-GUIDE = the secondary-index guide, verify the FTS cross-reference | MED |
| D6 | CHANGELOG [Unreleased] | the FTS wave = not changelogged (the Added: the FTS root-catalogue + the v3 cards + phase-2 + the machine-object + the ID-allocator + 54-JOURNAL + import-data/fts-rebuild/mcp-ping; the Fixed: the ID-allocator collision, the wrapper-fqcn postings, the analyzer static-init, the read-COMMIT FTS case) | the sync-issues.sh needs the tasks filed too (51/53/54/55 = the new files) | HIGH |
| D7 | FLAKY-LEDGER | the FTS fold-window pin (the timing-sensitive mount race) = not ledgered | the entries: the fold-window retry (the deterministic cells — the flake risk = LOW, but the ledger discipline), the 51 ladder S4 (the update-flow contract) | MED |
| D8 | EXPERIENCE-TOOLS / EXPERIENCE-DIRECT | no import-data/fts-rebuild/mcp-ping rows; the export-data restore recipe = absent | AGENTS-GUIDE/EMBEDDING = the tables landed ✓; the EXPERIENCE docs = the recipes home | MED |
| D9 | PERFORMANCE-RECOMMENDATIONS | the pre-leafscan FK numbers + no machine-object recommendation | the 53 flag = the perf lever for the engine-machinery-heavy workloads | MED |
| D10 | the model yaml / EMBEDDING §machine-object | the QWEN's EMBEDDING §Cascade row = landed ✓; the @XdStorageMachineObject = the user-facing doc? | the annotation = the engine-internal contract — EMBEDDING row enough; the MODEL-GUIDE §5 relations = the machine-object caveat | LOW |

## Phase 2 — THE COHERENCE PASS (the FTS docs across the surfaces)

The incremental sweep = each surface updated per round; the writer pass verifies:

- [ ] MODEL-GUIDE §9.1 vs AGENT-ACCESS /fts row vs SHELL-GUIDE ft row vs
      MCP_DOCUMENTATION storage_fulltext_search — the SAME terminology (the root
      catalogue, the matched roots, the v3 cards, the body-never-rides) everywhere
- [ ] the v3 card shape {id, title, words:{form:count}, tags, sentences[≤5]} +
      {score, fuzzy, field} (phase-2) = consistent across all four surfaces
- [ ] the durability story coherent: EMBEDDING §durability warning box ↔ the
      54 task ↔ BENCHMARKS §machine-object ↔ the durability map (id=25) ↔ the
      audit (id=84) — one story, the three modes OFF/JOURNAL/FULL named the same
- [ ] the recovery recipe (verify → rebuild-index → verify) = AGENT-ACCESS ✓ +
      the durability map + the map P2-1 status (partially closed)
- [ ] the 51-READCOMMIT contract (the re-save = the first-committer-wins
      refusal; the change flow = update()) = EMBEDDING §identity + GUIDE §upsert

## Phase 3 — THE NUMBERS MIGRATION

- [ ] BENCHMARKS §machine-object = landed ✓ (the ×5–7 table); verify the
      43-SIDEWALL references (the «~38 ms durability price» = revised where cited)
- [ ] the 43-SIDEWALL task/note (the wall ledger) = the sidecar write-throughput
      re-measured post-marking? (the sidewall instrument @Disabled — the dive
      = separate; the writer = the citation-only)
- [ ] the 47 walls @10⁵ = still deferred (the honest: not measured, the
      estimate-only disclosed — keep or run)

## Phase 4 — THE CHANGELOG + THE RELEASE NOTES

- [ ] the CHANGELOG Added: the FTS (the root catalogue, the v3 cards, the phase-2),
      @XdStorageMachineObject, the ID-allocator collision-aware, 54-FASTDURABLE
      (durableJournal), import-data/fts-rebuild/mcp-ping, the fold-window retry
- [ ] the CHANGELOG Fixed: the ID-allocator collision wall, the wrapper-fqcn
      postings, the analyzer static-init NPE, the read-COMMIT FTS case, the
      43-SIDEWALL revision note
- [ ] the announcement / the release notes: the FTS = the headline feature;
      the honest durability disclosure (the process-crash-safe by default,
      the power-loss = the flags)

## Phase 5 — THE TASKS/BOARD SYNC

- [ ] 51/53/54/55 = the task files carry `status: done (...)` ✓ (the sync
      contract met); 53 = `open` (the QWEN round) — verify the issues-sync
      picks up 51/53/54/55 as the new issues (the first push)
- [ ] the board (the base TaskEntry) = 47/31/51/53/54/55 statuses ✓ current

## Acceptance

- [ ] the drift list D1–D10: every row = fixed or «kept-as-labeled» verified
- [ ] the coherence pass §Phase 2 = green across the surfaces
- [ ] the CHANGELOG filled; the release notes drafted
- [ ] the estate ×1 green (the docs-only round; the gate ×3 = if the code moved)

Estimate: 1–2 sess.

## References

- docs/tasks/2.2.0/80-tech-writer-train-pass.md — the 2.2.0 precedent (the phases,
  the drift-list format, the honest closure);
- docs/analysis/DURABILITY_IMPLEMENTATION_PLAN.md + the durability map (id=25) +
  the audit (id=84) — the durability story sources;
- docs/analysis/FULLTEXT-SEARCH-DESIGN.md + MODEL-GUIDE §9.1 — the FTS contract;
- docs/BENCHMARKS.md §machine-object — the ×5–7 numbers;
- the tasks: 47 (done), 51 (done/PROBED-REFUTED), 53 (done/QWEN), 54 (done/
  LANDED-DEFAULT-OFF), 55 (done), 31 (done/both legs) — the ledger sources.

## THE ACCEPTANCE (the writer pass 2026-12-20 — the drift list resolved, each line with its fate)

| # | The fate |
|---|---|
| D1 | **FIXED** — the GUIDE FK bullet rewritten: the linear term (23–160×) named as the pre-fix 2.2.0 measurement (the task-21 keyed descent removed it — the flat constant today), the machine-object lever added; the Sources line = BENCHMARKS-HISTORY (the pre-fix numbers) + BENCHMARKS § FK A/B (recorded, not re-measured for 2.3.0). The MASTER-PLAN/BENCHMARKS-HISTORY mentions = the labeled historical context, verified-as-current. |
| D2 | **VERIFIED-AS-CURRENT** — the EMBEDDING durability = the modern three-mode story (the PROCESS-CRASH-SAFE-ONLY warning + `durableWrites` + the JOURNAL/commit fsync detail; BENCHMARKS carries JOURNAL). The durability map (the base id=25) = healed in the audit round (id=84). |
| D3 | **VERIFIED-AS-CURRENT** — no «not consecutive» claim anywhere; the GUIDE carries the deferred-id contract (the same-instance backfill; id set → update). The allocator story rides the CHANGELOG Fixed (below). |
| D4 | **VERIFIED** — the durability map healed live in the audit round; the three modes named the same in EMBEDDING/BENCHMARKS/the CHANGELOG (this round). |
| D5 | **FIXED** — the DECISION-GUIDE niche line rewritten (the FTS landed: the word-family + fuzzy + BM25; the Lucene reasons = the phrase/proximity + the analyzer ecosystem). The README line had the SAME drift harder: it claimed «for the BM25 rank, stay with Lucene» — **BM25 landed in phase-2**; fixed. |
| D6 | **FIXED** — the FTS wave is CHANGELOGGED: the Added (the FTS engine 47/55, the tools wave incl. data-diff/11, 53 MACHINEOBJ, 54 JOURNAL) + the Fixed (the ID-allocator wall, the wrapper-FQCN postings, the catalogue hardening). The 51-READCOMMIT stays out of Fixed by design (PROBED-REFUTED for the FTS case; the general read-commit = the OPEN task). |
| D7 | **VERIFIED-N/A** — docs/history/FLAKY.md is FROZEN by design («a new flaky = a new investigation, not an edit here»); no fold-window flake was observed (the pins A–D are deterministic) — nothing to ledger. |
| D8 | **FIXED** — EXPERIENCE-TOOLS gained the 2.3.0 additions section (import-data, fts-rebuild, data-diff, the headers). |
| D9 | **FIXED (as the GUIDE lever)** — the recommendations' home moved to history/ (the GUIDE links it ✓); the machine-object recommendation now lives in the GUIDE tuning bullets with the BENCHMARKS § machine-object pointer. |
| D10 | **VERIFIED** — the machine-object = the EMBEDDING row + the GUIDE lever + BENCHMARKS §; no user-facing annotation guide needed (the engine-internal contract). |

## The NEW drift (found by this pass — the today-rounds)

| # | The drift | The fate |
|---|---|---|
| N1 | `data-diff` documented NOWHERE (the DEPLOYMENT verbs, the agent catalogs, README) | **FIXED** — DEPLOYMENT + README + EXPERIENCE-TOOLS carry it |
| N2 | the README's own niche line understated the landed BM25 | **FIXED** |
| N3 | the TOOLSERG headers contract undocumented | **FIXED** — DEPLOYMENT + EXPERIENCE-TOOLS |
| N4 | the README «14 subcommands» vs 19 actual | **FIXED** |
| N5 | the machine-object perf lever absent from the GUIDE tuning | **FIXED** |
| N6 | the FTS-wave CHANGELOG holes (the D6 detail) | **FIXED** |

## The phase-2 coherence spot-check

- [x] the FTS terminology across MODEL-GUIDE §9.1 / AGENT-ACCESS / SHELL-GUIDE ft / MCP_DOCUMENTATION — **consistent** (the ranked knowledge cards + the cap-5 sentences + the `--index` scope + the RU/EN stemming named identically; the surfaces do not use the literal «root catalogue» phrase outside the internals — coherent as-is);
- [x] the durability story: the three modes (OFF / JOURNAL / FULL) named the same in EMBEDDING + BENCHMARKS + the CHANGELOG (this round);
- [x] the recovery recipe (verify → rebuild-index → verify) = AGENT-ACCESS ✓ + the map;
- [x] the 51 contract (the re-save = the first-committer-wins refusal; the change flow = update()) = EMBEDDING/GUIDE ✓.
