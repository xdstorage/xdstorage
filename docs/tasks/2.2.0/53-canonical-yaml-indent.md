---
title: "[2.2.0][CANYAML] The storage format is one tab away from canonical YAML — the indent unit, the tolerant reader, the lazy migration"
labels: [2.2.0-train, P2, engine, serialization]
status: open (2026-12-03: filed from the maintainer's agent-readability concern; the scheduling — the 2.2.0 tail (recommended: cheap and it arms the agent-store announcement) vs 2.3.0 — the maintainer's call)
---

## Summary

The on-disk format is **structurally canonical YAML already**: `key: value` mappings,
`- ` sequences, single-quoted scalars (the canonical apostrophe-doubling), nested
mappings, comments — verified on real fragments (the structure records, the data
fragments, the commit journal; 2026-12-02 sample). The ONE fatal deviation: **the
indentation is TAB characters** — the YAML spec forbids tabs in indentation, so every
standard parser (python-yaml, yq, IDE plugins, every AI-agent toolchain) rejects the
file on the first indented line. A second deviation: mixed line endings (the structure
and golden files CRLF, the commit journal LF — YAML accepts both; the writer policy is
undefined). The task: the writer emits the fixed-width-space indent, the tokenizer
reads BOTH forms during the compat window, the migration is lazy on rewrite (the
PORTREL pattern), `verify()` warns on the unmigrated tab files.

## Why

- **The AI-agent direction is the product's stated goal** (the maintainer, 2026-12-03).
  An LLM agent reads the tab form AS TEXT fine — but the moment an agent pipes the
  folder through ANY YAML tooling (yq, python-yaml, an IDE) it gets a hard parse error,
  and — the worse footgun — **an agent EDITING a memory file emits SPACES by default**,
  which the tab-counting tokenizer cannot see: the co-editing workflow the git-pushable
  memory store promises breaks on every edit.
- **The size surprise**: this is NOT an FP-9-class format program. The structure is
  canonical; the scalar forms were canonized by task 40 (the line-safe double-quote
  form, the apostrophe doubling). What remains is the indent unit, the line-ending
  policy, and the compat window — PORTREL-scale (~1–2 sessions), not a re-architecture.
- The tokenizer's cost model survives unchanged (the indent loop counts spaces instead
  of tabs — same shape, same speed; the task-25 parse wins do not regress).

## Scope

1. The design note (thin): the indent WIDTH (2 vs 4 — canonical habit vs the depth: the
   real fragments reach 7 levels), the tolerant-reader rules (a file is ONE style or the
   other — mixed indents within a file = the LOUD refusal, the ambiguity is unsound to
   guess; the style detected per file from the first indented line), the lazy-migration
   scope (which writers migrate on which rewrite — the full writer inventory: objects,
   the structure records, the commit journal, the search journal, `.xdstorage.meta` —
   the inventory decides which are user-facing YAML and which stay internal), the
   line-ending policy (LF on rewrite; the reader stays line-ending-agnostic — the
   CRLF files read fine today).
2. The implementation: the writer emits the space indent; the tokenizer computes the
   level for both forms; `verify()` gains the `TAB-INDENTED FILE` finding (the
   unmigrated marker — the PORTREL RECORDED-PREFIX analog); the golden tab fixtures
   (layout200-golden) stay as the LEGACY compat fixtures.
3. The pins (the acceptance is the AGENT story, not the engine's):
   - **the standard-parser round trip**: every file of a new-format folder passes
     `python-yaml.safe_load` / `yq` without error (red-before: the tab folder fails
     today with «found character '\t' that cannot start any token»);
   - the legacy tab folder opens, reads and round-trips (the compat window);
   - the space folder round-trips byte-stable (the writer idempotent);
   - the mixed-indent file = the loud refusal naming the file and the line;
   - an agent-authored SPACE edit of a migrated file is read correctly (the co-editing
     workflow the git-pushable memory store promises).
4. The gates: the full suite ×3 (the Maven lines), the property estate, doc-contract,
   the scan_cold numbers unchanged (the task-25 win must not regress — the same shapes
   before/after).
5. The docs: EMBEDDING (the format section: «canonical YAML since 2.2.0; the ≤2.1.x
   folders read as-is, migrated lazily on rewrite»), the CHANGELOG §Changed entry
   (disclosed: the on-disk indent form), GUIDE's format mention.

## Out of scope

The full-YAML parser (anchors/aliases/tags/multi-doc — the engine writes and reads the
canonical SUBSET it emits; a third-party YAML dependency stays out per the
minimal-footprint positioning); the FP-9 binary format (the separate recorded verdict:
2.3.0+ candidate, the gate GO archived); re-encoding the scalar forms (task 40 did
them); rewriting `layout200-golden` fixtures to the space form (they ARE the legacy
compat fixtures).

## Acceptance criteria

- [ ] The standard-parser acceptance green (the new-format folder through python-yaml/yq).
- [ ] The legacy tab folder opens/round-trips; the mixed-indent file refused loudly.
- [ ] verify() reports the unmigrated tab files; the lazy migration on rewrite proven.
- [ ] The scan_cold shapes unchanged (the task-25 win intact, the numbers cited).
- [ ] The full suite ×3 + the property estate + doc-contract green.

Estimate: ~1–2 sessions (the thin design half + the writer/tokenizer change + the pins).

## References

- The live samples verified 2026-12-03: `facade_stress_db/structure/*.yaml`,
  `layout200-golden/data/**` (the tab indentation `cat -A`-proven; the `key: value`
  structure otherwise canonical), `facade_stress_db/tx-commit.yaml` (LF).
- `XdStorageYamlTokenizer.java:125-130` — the tab-count indent loop (the whole
  mechanism; the fix site).
- Task 40 YAMLSTR (the scalar forms already canonical), task 52 PORTREL (the
  lazy-migration + verify()-warning pattern this task follows), task 25 PARSEALLOC
  (the parse wins this task must not regress).
- The maintainer's agent-readability concern (2026-12-03) — the filing reason.
