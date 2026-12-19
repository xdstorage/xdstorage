---
title: "[2.3.0][TW-SIMPLIFY] The documentation simplification pass — ONE reader route, ONE number per document, the sentences ≤25 words, the evidence moved to Sources, the honest-word purge, the CHANGELOG to Keep-a-Changelog, the README to ~150 lines — AFTER 56 (the facts first, the simplification second: together they conflict on the same paragraphs)"
labels: [2.3.0-train, P1, docs, release-prep]
status: open — RE-SCOPED 2026-12-20 (after 56 landed b4fc3672): the FACTS layer is now clean (the drift list resolved, the CHANGELOG complete), so 57 runs on clean ground; the remaining = the reviewer's plan verbatim: the guides keep only the current behavior (the history → CHANGELOG/BENCHMARKS-HISTORY), the evidence OUT of the sentences (the Sources tails), ONE number per document (the README ×4 write-speed rows), the ≤25-words sentences, ONE reader route + the docs/README.md TOC. The exemplar (the GUIDE FK-cost 4 sentences) = DONE by 56 (the D1 rewrite) — use it as the pattern. (filed 2026-12-18 from the external reader review (the maintainer forwarded; the reader = the fresh eyes on main 3cc5563): four root causes named — the history inside assertions, the evidence inside sentences, one number in many places, no single route; the verifier: all the loud claims spot-checked by zcode (the write-speed ×4 in README, honest ×88, the broken sentence 199-206) — CONFIRMED)

## Summary

The documentation is written for the person accepting the proofs, not the person
reading. FOUR root causes, ONE remedy (separate the reading text from the proofs
and the history):

1. **The change history inside the assertions.** GUIDE:364-378 (the FK cost, 15
   lines) tells the linear past, the task-21 fix, the fresh numbers, the labeled
   historical rows — the reader needs three sentences: reads free, writes a
   small constant factor more, does not degrade with the relation count.
2. **The edit-on-edit breaks the grammar.** README:199-206: «is fixed; 160.3× →
   19.7× at 100k relations)» — the stray paren, no subject for «is fixed».
3. **The evidence inside the sentences.** 61 task-file links in README+16 guides
   (27 in SEARCH-GUIDE, 15 in EMBEDDING), ~125 test class names, 54 nested
   parens. The README «What's new»: 8 bullets with 18 task codes.
4. **One number in many places diverges.** The write speed in README ×4:
   line 13 «~10k journaled», line 150 «~10³ tx/s», line 163 «>10³ writes/s»,
   line 195 «~3.1k/~8k» — the 5000-writes/s reader gets both yes and no.
5. **The other facts drift too**: the window 10⁴–10⁵ (README) vs «up to 2·10⁵»
   (DECISION-GUIDE:13,22,38); «1,300+-test suite» vs 1852 methods; README:281
   «ONE index per class» vs the repeatable indexes (EXPERIENCE-MODEL:44).
6. **No single route**: the README = 3 pointers («The full guide», «The fast
   lane», the «I want to» table); «operate a folder» → 4 docs; AGENTS-GUIDE vs
   AGENT-ACCESS-GUIDE = one word apart; no TOC in any of the 16 guides; no
   docs/README.md.

## THE STEPS (the reviewer's plan, the order fixed)

### Step 1 — the guides keep ONLY the current behavior
- The change history → CHANGELOG + BENCHMARKS-HISTORY
- The «if your folder is an older version» notes → one upgrade page
- The exemplar (the GUIDE FK-cost 15 lines → 4 sentences):
  *Cost. Reads through a relation cost nothing extra. Writes with foreign keys
  on cost a small constant factor more, and the factor does not grow with the
  number of relations. Keep foreign keys on for integrity; turn them off only
  in hot write loops. Numbers: BENCHMARKS, the FK A/B section.*

### Step 2 — the evidence OUT of the sentences
- The section tail line: «Sources: test, task, run» — or the invisible
  `<!-- pin: TestName -->`
- The tech-writer skill rule (every number cites the evidence) STANDS — only
  the citation place moves
- The exemplar (README:119-121): the three «(55)/(62)/(74)» cites → the plain
  reader sentence

### Step 3 — «ONE number lives in ONE document»
- The performance numbers = BENCHMARKS + the DECISION-GUIDE table only
- The other docs state the conclusion in words and reference
- The README: ≤3 headline numbers
- **The DOCSLINT test**: README/GUIDE red when a number with a unit appears
  outside the allowed list (the November evidence: CHANGELOG edited 108×,
  EMBEDDING 79×, README 41× — without the test the numbers drift again)

### Step 4 — ONE pointer + the TOCs
- The README keeps the «I want to» table: one primary doc per row, the rest
  «подробнее»
- NEW docs/README.md: the three-shelf map («начать», «по задаче», «мейнтейнеру»)
- The TOC in every guide >300 lines (GUIDE/EMBEDDING/SEARCH-GUIDE ≈ 1000 lines
  each; the GUIDE TOC = maintained by hand in README — 22 links — and drifts)

### Step 5 — the working materials OUT of the reader's sight (the files stay)
- Stop citing tasks/analysis/history from the reader docs (= step 2's effect)
- The tasks/ entry banner «для мейнтейнера»
- The folder move = DEFERRED (the sync-issues.sh + issues-sync.yml depend on
  the docs/tasks paths)
- docs/perf (~150 MB): keep the manifests/digests in the repo, the raw
  profiler records → the release artifacts

### Step 6 — THE SENTENCE RULES + THE SMALL STUFF
1. ≤25 words per sentence (README:191-206 = ONE 104-word sentence)
2. ≤1 paren per sentence, no nesting (54 nested in README+16 guides, GUIDE = 12)
3. The caps only for the API names (SAME/BOTH/FIRST read as the usable names)
4. ≥4 «param = value» rows → a table (EMBEDDING:637-665 = a 295-word paragraph,
   15 settings, 19 parens → a 15-row table)
5. ONE cross-doc example (the ships/crew, the solar system, the tasks, the
   notes = four domains today → one)
6. «honest» purge (88 uses in 17 docs — the self-assessment reads, the
   limitation speaks: «The honest limitation: write throughput» → «Write
   throughput»)
7. No language mixing (the «ИСТОРИЧЕСКИЕ ДАННЫЕ» insert in BENCHMARKS/
   BENCHMARKS-HISTORY)
8. CHANGELOG → Keep a Changelog (2.2.0 Dec-7 after 2.1.2 Nov-23; the sections
   Fixed/Added/Changed/Fixed/Changed; a 20-line entry → 5 + the task code at
   the end)
9. README → ~150 lines (from 359): what/quick-start/when-not/mini-table/
   pointer/build; «What's new» → CHANGELOG; the write-throughput history →
   DECISION-GUIDE; the released (2.2.1 from Maven Central) vs the unreleased
   (2.3.0 FTS) separated

## THE CONSTRAINTS (what must not break)

- DOCSLINT: the links/anchors in README, GUIDE, EMBEDDING, DECISION-GUIDE,
  CHANGELOG
- SearchGuideExamplesTest: the SEARCH-GUIDE examples are cited from the test
- The steps = compatible: the citations move or drop, the example CODE untouched

## THE ORDER (the reviewer's)

**AFTER 56-tech-writer-pass** (56 = the facts order, this = the simplification;
they touch the same paragraphs — together they conflict). The work order inside:
the steps 1-3 (the current-behavior + the evidence-out + the number-rule) →
the step 4 (the routes/TOCs) → the step 5 (the materials) → the step 6 (the
rules) → the CHANGELOG.

## Acceptance

- [ ] The README ≤150 lines, one route, ≤3 headline numbers
- [ ] docs/README.md = the three-shelf map
- [ ] The TOCs in GUIDE/EMBEDDING/SEARCH-GUIDE
- [ ] «honest» purged; the sentences ≤25 words; the parens ≤1/sentence
- [ ] CHANGELOG = Keep a Changelog order
- [ ] DOCSLINT green; SearchGuideExamplesTest green
- [ ] The estate ×1 green (the docs-only round)
- [ ] docs-map.md updated (the 8 unlisted guides — done 2026-12-18 in this
      filing round)

Estimate: 1–2 sess (after 56).

## References

- docs/tasks/2.3.0/56-tech-writer-pass.md — the predecessor (the facts order);
- docs/tasks/2.2.0/80-tech-writer-train-pass.md — the 2.2.0 precedent;
- docs-map.md (.agents/skills/architect-analysis/references/) — updated in this
  filing round;
- README.md:13,150,163,195,199-206,281 — the divergence evidence.
