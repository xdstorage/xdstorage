---
title: "[2.2.0][AGENTSGUIDE] The AI-agent guide: the tools, the recipes, the JSON reading guide, the trust model, the limitations — written FOR the technical writer"
labels: [2.2.0-train, P2, docs]
status: in-progress (2026-12-04: docs/AGENTS-GUIDE.md WRITTEN — all seven sections of the prepared structure filled with the pinned facts (the walkthrough, the 9-command catalog + the exit contract, the honest JSON reading incl. the 59 live-counts fix (the limitation LIFTED — the guide reflects the fixed state), the trust model incl. the 61 landed state (the findings = FIXED, not the known limitations), the concurrency story, the recovery recipes, the honest limitations); the README docs-table row added; THE DRIFT CLAIM DISPROVED: the README snippet compiles against the current jar — the (String, String, int, FilesFormat) overload EXISTS (the 2026-12-03 probe was stale); the remaining = the writer's prose pass over the structure)
---

## Summary

A dedicated **AGENTS guide** (a new document, EMBEDDING-adjacent) written for the
technical writer with the structure, the facts and the recipes PREPARED — the writer's
job is the prose, not the archaeology. The audience: an AI agent (or its operator)
adopting XdStorage as the local memory store. The maintainer's framing: «понятное ИИ
агенту описание инструментов + рецепты».

## The prepared structure (the writer fills the prose)

1. **The adoption walkthrough** — the AGELIFE script's six phases narrated (the
   build-from-source, the schema, the fill, the wrappers, the CLI, the adverse checks);
   the script itself is the runnable form.
2. **The tools catalog** — all 9 XdToolsCli subcommands: the exact command lines, the
   exit codes 0/1/2/3 (the CONTRACT table from task 56), what each --json field means,
   what an agent should do per verdict (OK / WARNINGS / findings → recipe).
3. **Reading the JSON** — the inspect/export shapes field-by-field; **THE HONEST
   LIMITATION from the multi-agent probe**: the live-folder inspect counts BASE-file
   records only (`records: 0` while the journal holds the commits — task 59 fixes the
   counter; until then the guide says: «the live counts are base-only; prefer the
   closed-folder inspect or the post-close one»).
4. **The trust model** — what the gate refuses and why (the task-37 story), the
   allowForeignClasses escape, the PR-135 follow-ups (the containers bypass, the
   forgeable anchor — task 61's territory, named as the known limitations with the
   workarounds).
5. **The concurrency story** — one writer + the lock-free readers, the loud
   single-writer refusal (the holder pid in the message), the backupTo fan-out for the
   per-agent copies; what is explicitly NOT supported (the multi-writer) and where that
   decision lives (task 59, 09/20).
6. **The recovery recipes** — the task-19 automated recipe + the manual cells (the
   torn base, the redirect copies, the tab-indent legacy).
7. **The README quickstart drift fix rides here**: the README's open-snippet calls the
   NONEXISTENT `newOrGetFileStorage(name, folder, 250, FilesFormat.YAML)` overload (the
   jar carries three, without FilesFormat — found by the 2026-12-03 probe); the docs
   pass re-verifies EVERY quickstart line by compiling it.

## Out of scope

The API javadoc (the codegen-owned surfaces keep theirs); the marketing copy (task 11
consumes the guide); the translation.

## Acceptance criteria

- [x] The AGENTS guide published (docs/AGENTS-GUIDE.md; the README docs-table row added).
- [x] Every CLI subcommand documented with the exit codes + the --json fields (the
      writer cross-checks against XdToolsCli --help and the 56 contract pins).
- [x] The README quickstart compiles — THE DRIFT CLAIM DISPROVED: the snippet compiles
      against the current 2.2.0 jar (the (String, String, int, FilesFormat) overload
      exists; the 2026-12-03 probe claim was stale). No fix needed.
- [x] The known limitations named honestly — UPDATED: the live-counts limitation is
      FIXED (task 59; the guide reflects the fixed state); the trust follow-ups are
      LANDED (task 61); the remaining honest limitations = the live estimates, the
      search-tree torn base (task 62 in design), the multi-writer scope, the sticky
      allowance flag.
- [ ] The doc-contract green — rides the RC-phase gates.

Estimate: ~1 session (the writer) + the prepared-structure review.

## References

- The IPO directive (2026-12-03); the AGELIFE script (task 57); task 56 (the CLI
  contract table); task 59 (the concurrency findings); the 2026-12-03 probe (the
  README overload drift, the live-counts limitation).
