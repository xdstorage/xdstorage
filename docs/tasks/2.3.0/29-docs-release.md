---
title: "[2.3.0][DOCS-RELEASE] The release-day checklist — open until the actual v2.3.0 tag"
labels: [2.3.0-train, docs, release]
status: open — THE RELEASE-DAY CHECKLIST (rewritten 2026-12-20 from the January finalization: the finalization itself LANDED in 56/57/64/66/68 — this file now = the compact «in the tag day, verify X» list; Q3 of the owner-question protocol, answer B)
---

# The release-day checklist (v2.3.0)

1. **Push** the local commit stack to main; the CI gate green (the warm-cache lesson: the first run after the pom changes = the cold .m2 — the infra flake is possible, re-run once).
2. **The version sanity**: the root pom = 2.3.0 (the single source of truth → `/xdstorage.properties` → `getVersion()`), the CHANGELOG `[Unreleased]` renamed to `[2.3.0] — <date>` (Keep a Changelog order intact).
3. **The local release-shaped build**: `mvn -Prelease -Dgpg.skip=true verify` — the binary + the sources + the javadoc jars build, `doclint` green.
4. **The estate ×1**: the full engine suite + the tools suite green on the release commit (the docs-contract tests included: DOCSLINT, AdoptionDocs, SearchGuideExamples).
5. **The CI jobs on the release commit**: the gate + jdk21 + agent-lifecycle + **bare-jre** (a real JRE, javac absent, write→read→FTS).
6. **Tag** `v2.3.0` and push the tag → the `release` workflow (the signing, the Central Portal publish, `waitUntil: published`).
7. **Central visibility**: io.github.xdstorage:xdstorage + xdstorage-tools + xdstorage-codegen-maven-plugin = 2.3.0 (the plugin = the version the consumers pin).
8. **The published-artifact smoke**: the quickstart against Central 2.3.0 on a bare JRE (`run-on-jre.sh` with the dependency swapped from the local build to Central).
9. **The docs/versions sweep**: the README dependency block 2.2.1 → 2.3.0, EMBEDDING/the plugin snippets, DEPLOYMENT the jar names; the MEMORY.md (the agent base) the session records.
10. **The eval company + the announcement**: notify; the announcement text = the docs/ + the marketing note (the base id=1004 era) refreshed with the 2.3.0 headline (the FTS, the KB stack, the bare-JRE guarantee, data-diff).

The superseded finalization details (the WHAT-was-written history): 56 (the writer pass), 57 (the simplification), 64 (RELEASEDOCS: DEPLOYMENT/MCP_DOCUMENTATION/bare-JRE CI), 66 (the consumer JRE verification), 68 (the QWEN fixes + the base guide v2).
