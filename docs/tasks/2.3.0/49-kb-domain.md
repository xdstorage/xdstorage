---
title: "[2.3.0][KBDOMAIN] The knowledge-base domain model — kind + topic fields on MemoryEntry (the docs/-folder analog), the probe TTL cleanup, the structured navigation in the memory tools, the backfill migration; the class-split = the YAGNI boundary"
labels: [2.3.0-train, agents, memory, kb, structure, p1]
status: done (2026-12-20, SUPERSEDED+IMPLEMENTED by the KB program 59–63: the kind/topic idea grew into the full KB domain model (io.github.xdstorage.model), the live base ~/xdstore-kb migrated (428 documents + 181 tasks + 576 edges), the memory_* tools serve it; this file's checklist is the historical record)

## Summary

The shared base today = ONE flat record type (MemoryEntry) organized by the
free-form tags and the slug conventions. The pains (all lived 2026-12-15/16):
(1) THE PROBE POLLUTION — the test probes (eco-probe, rebuild-probe,
clean-cp-probe) live beside the playbooks forever; (2) THE TAG SOUP — the
free-form tags with no hierarchy or dictionary (the QWEN's bracket-mangled
«[fts» vs the clean «fts»); (3) THE FINDING BY HAND — «the latest FTS
notes» = recent + search + the slug guessing; (4) THE TYPE MIX — the
directives, the lessons, the reviews, the session digests, the prompts = one
pile with no kind or lifecycle.

THE DESIGN (the light-first, the docs/-folder analog): the structure =
COARSE like the folders, the content stays free like the files.

1. **`kind`** — the enum field on MemoryEntry:
   `knowledge | directive | skill | digest | review | probe`
   (the default for the legacy = `knowledge`).
2. **`topic`** — the path string, THE DOCS/-FOLDER ANALOG:
   `engine/durability`, `agents/mcp`, `process/releases`,
   `kb/meta`... The hierarchy via the prefixes; the index by the prefix =
   «open the folder».
3. **THE PROBE TTL**: the kind=probe records = cleaned after 24 h (the
   watchdog task family — the 46 ECOSTAB synergy; the cleanup script or the
   sidecar daemon = the implementation decision).
4. **THE NAVIGATION TOOLS**: memory_search gains `kind`/`topic` filters
   (the combined with the text); memory_tags groups by the kind/topic; the
   new `memory_topics` = the folder listing (the topic prefix tree with the
   counts).
5. **THE WRITE DISCIPLINE**: the MCP write tool requires-or-infers the kind
   (the default knowledge; the probes = explicit kind=probe) + the topic
   hint from the slug prefix (the soft guidance, not the gate).

**THE YAGNI BOUNDARY (the explicit non-goal):** the separate classes
(DirectiveEntry, SkillEntry...) = NOT now. The fields of the kinds do not
genuinely diverge yet (a directive vs a lesson = the semantics difference,
not the structure). The split trigger = DOCUMENTED: when a kind needs its
own lifecycle fields (the Directive = the enforcement/supersession chain),
split THAT class with the migration (the kind field = the ready selector).

## The complementarity with 47 FTS

The layers do not compete: **FTS = the finding by content** («что написано
про запуск»), **kind/topic = the finding by structure** («все директивы по
релизам», «открыть agents/mcp»). The agent workflow = the docs/ analog:
topic → the folder view → FTS inside → read by record.

## THE TOOLS (the full surface)

| Surface | Tool | Change |
|---|---|---|
| The engine | MemoryEntry | + `kind` (the String enum, the indexed), + `topic` (the String path, the indexed by the prefix) |
| The MCP | `memory_search` | + `kind`, `topic` (the prefix match), the combined with the text |
| The MCP | `memory_tags` | + the grouping by kind/topic (the counts) |
| The MCP | `memory_topics` (NEW) | the topic prefix tree with the record counts — «open the folder» |
| The MCP | `storage_write` / the write tools | the kind required-or-inferred (the default knowledge), the topic hint |
| The sidecar | `GET /search`, `GET /tags` | the same kind/topic filters |
| The watchdog | the probe cleanup | the kind=probe ∧ older-than-24h → delete (the 46 synergy) |

## THE MIGRATION (the backfill on the live base)

The heuristics pass over the existing records:
- author=zcode ∧ the slug matches ~(prompt|review|survey|design|answers) →
  digest/review/knowledge by the pattern;
- the probes (the slug ~probe ∧ the body ≈ "probe") → kind=probe;
- the directives (the maintainer's directives, the discipline notes) →
  directive;
- the topics = by the content keywords (fts→search/fts, mcp→agents/mcp,
  journal/recovery→engine/durability, release/train→process/releases...);
- THE REPORT: the counts per kind/topic before/after (the honest migration
  summary to the base).

## THE TESTS (the red-before pins)

1. **`KbKindTopicModelTest`** — the fields on MemoryEntry: the kind = the
   valid enum, the topic = the path format; the defaults for the legacy
   (knowledge/""), the loud refusals for the invalid kind.
2. **`KbSearchFiltersTest`** — memory_search {kind, topic, the combined
   with the text}; the topic prefix match (engine/ hits engine/durability);
   the combined filters = the AND.
3. **`KbTopicsNavigationTest`** — memory_topics = the prefix tree with the
   counts; «open the folder» = the topic listing serves the records.
4. **`KbMigrationBackfillTest`** — the heuristics on the fixture base: the
   counts, the spot checks (the probe → probe, the directive note →
   directive), the idempotence (the second run = no change).
5. **`KbProbeTtlCleanupTest`** — the kind=probe older-than-24h = deleted;
   the fresh probe = kept; the non-probe = never deleted.
6. **`KbCompatLegacyNotesTest`** — the legacy notes without the
   kind/topic = the default kind=knowledge, the queries work, the tools
   tolerate.

## Acceptance

- [ ] The fields + the model inventory (the pin 1) + the indexes
      (by_kind, by_topic).
- [ ] The search/navigation filters per the pins 2–3; memory_topics
      landed.
- [ ] The migration run on the production base: the report to the base
      (the counts per kind/topic), the spot checks green.
- [ ] The probe TTL active: the pollution gone (the cleanup pin 5 + the
      watchdog integration).
- [ ] The compat per the pin 6 (the legacy notes = the default kind).
- [ ] The playbook (mcp-agent-playbook) + the pitfalls updated: the
      kind/topic discipline at the writes.
- [ ] The estate ×3 green.

Estimate: 1 sess (the fields + the tools + the migration; the TTL = the
small).

## References

- The design discussion (2026-12-16, the maintainer + zcode) — this task
  compiles it;
- [46 ECOSTAB](46-ecosystem-stability.md) — the watchdog synergy (the TTL
  cleanup);
- [47 FTS](47-fts-fulltext.md) — the complementary retrieval layer;
- mcp-agent-playbook (id=1602) + mcp-pitfalls-catalogue (id=1603) — the
  discipline consumers;
- the docs/ folder — THE ANALOG this model mirrors.
