---
title: "[2.2.0][LICNOTICE] The NOTICE file + the Apache-2.0 license headers — the attribution conventions"
labels: [2.2.0-train, P3, chore, docs]
status: done (2026-12-06: NOTICE at the root (the copyright = Evgeny Korolev per the pom developers entry — FLAGGED to the maintainer: the git signature carries a different email, the holder form is the maintainer's final call); the Apache-2.0 headers swept onto all 787 source files (the sweep commit = pure line-shifts, .git-blame-ignore-revs prepared); the enforcement decision = the explicit NO-GATE (the grep-proof is the check; the checkstyle Header rule would pin the exact template — not worth the build coupling, recorded); the generated-wrappers attribution in EMBEDDING + NOTICE; the contribution note in README (inbound=outbound, no CLA, DCO appreciated); the suite ×1 = 1922/0f/0e/7s, javadoc:jar -Prelease green (the headers change nothing for javadoc))
---

## Summary

The project is Apache-2.0 (the root `LICENSE`, the pom `<licenses>` block, Central).
Legally sufficient — but the ecosystem conventions it usually ships with are absent:
no `NOTICE` file, no license headers in the source files. This task adds both, plus
the generated-wrappers attribution line and the enforcement decision.

## Scope

1. **The `NOTICE` file** (the root, the Apache convention): the project name, the
   copyright line and the attribution paragraphs. THE DECISION POINT: the copyright
   holder's form («Evgeny Korolev» / «the XdStorage maintainers» — the pom's developer
   entry says one thing, the git signature another; the maintainer picks).
2. **The license headers**: the short Apache-2.0 boilerplate (the copyright line +
   the two-line license reference) on every `src/main/java` file — a mechanical sweep
   (the script; the task-34 exec-sweep pattern). The generated-code tree stays out.
3. **The enforcement decision**: a checkstyle `Header`/`RegexpHeaderrule` (the
   fail-fast gate would red ALL legacy files → the sweep MUST land first, then the
   check — the task-34 ratchet order) or the grep-proof-only (no gate rule). Decided
   and recorded.
4. **The generated-wrappers attribution line**: one paragraph in EMBEDDING (the
   codegen section) + optionally NOTICE: the wrapper classes the build-time plugin
   writes belong to the consumer's build; the Apache-2.0 on the generator imposes
   nothing on the generated output (the common Apache-ecosystem position, stated so
   embedders stop asking).
5. **The contribution note** (a line in CONTRIBUTING-or-README): inbound = outbound
   (the Apache-2.0 default; no CLA); optionally the DCO `Signed-off-by` convention
   for PRs — the maintainer's call, either answer closes the item.

## Out of scope

The license CHANGE (Apache-2.0 stays); the CLA/ICA (the heavyweight legal machinery —
only if a corporate adoption ever happens); the third-party license REPORT generation
(the license-maven-plugin — a phase-2 candidate: the deps are clean — commons-lang3
Apache-2.0, slf4j-api MIT — but the generated report is the distribution convention);
the `io.github.xdstorage` groupId/trademark registration questions.

## Acceptance criteria

- [ ] `NOTICE` at the root with the maintainer-chosen copyright line.
- [ ] The headers on every src file (grep-proof: zero files without the boilerplate).
- [ ] The enforcement decision recorded (the gate rule or the explicit no-gate).
- [ ] The generated-wrappers attribution line in EMBEDDING.
- [ ] The suite green (the sweep touches only comments — the compile is the oracle).

Estimate: ~0.5 session (the sweep + NOTICE + the docs lines).

## References

- The license Q&A (2026-12-03): Apache-2.0 = what it gives/requires; the deps chain
  clean (commons-lang3 Apache-2.0, slf4j-api MIT; the enforcer L-3 keeps the jar
  slf4j-api-only); no copyleft contamination.
- Task 34 CHECKSTYLE (the sweep-then-ratchet pattern; the fail-fast gate constraint).
- The self-authored evaluation §3.1 (the license row: Apache-2.0 confirmed).
