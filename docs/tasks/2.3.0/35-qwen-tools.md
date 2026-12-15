---
title: "[2.3.0][QWENTOOLS] The tool-loop harness for local models — QWEN chooses the memory tools itself (list/search/read/write) instead of the whole-dump context; the token economy measured against the dump-and-ask"
labels: [2.3.0-train, agents, experiment, tools]
status: done (2026-12-12, feature/agent-memory): THE TOOL-FOLLOWING PROVEN — the local Qwen3.8-35B-A3B-Distill navigated …)
---

> done (2026-12-12, feature/agent-memory): THE TOOL-FOLLOWING PROVEN — the local
> Qwen3.8-35B-A3B-Distill navigated the tool catalog by the schemas alone: memory_list → the
> markdown table of the notes; memory_search TXJOURNAL → the honest «none found» + the alternatives
> offered; memory_write → «Memory note created successfully! ID: 201» — the write through the gated
> POST /write → the sidecar → the engine, VERIFIED by the independent CLI list. THE TOKEN ECONOMY:
> 633–829 tokens per question vs the v1's ~35k prefill = ~40x. The harness:
> scripts/qwen_memory_tools.py (the four flat functions list/search/read/write, the stateless
> rounds, the tool failures = the results the model adapts to, the tokens printed per round). The
> loop ran against the sidecar --write on the tm base (the Task schema = the natural memory carrier;
> the MemoryEntry-base mismatch = the trust gate's correct refusal, the demo lesson). The remaining:
> the multi-round deep-dive (the follow-up questions in one session) — the v2 nicety. on) — the
> dump-and-ask v1 proved the memory loop; this round proves the model can NAVIGATE the memory
> itself)


## Summary

v1 (30) put the whole memory (128KB) into the system prompt — the model answered well
but paid ~35k prefill tokens per question and the truncation cut the corrections at
the tails. This round: the tool-loop harness — the model sees FOUR flat functions
(memory_list / memory_search / memory_read / memory_write) with explicit schemas,
decides which to call, the harness executes against the sidecar and feeds the results
back. The context carries only what the model asked for.

## The harness contract (scripts/qwen_memory_tools.py)

- llama.cpp /v1/chat/completions with the tools param (--jinja template);
- the functions over the sidecar HTTP (the same XdAgentAccess internals):
  memory_list → the slugs + the descriptions; memory_search {text} → the
  case-insensitive contains over the slug/title/body (the scan; the indexed seek =
  the v2 when the base outgrows the scan); memory_read {slug} → the full note;
  memory_write {title, status, priority?} → the gated POST /write;
- the max 6 tool rounds per question; the token usage printed per round;
- the stateless between the questions (the memory = the sidecar's, not the context's).

## What this experiment proves

1. **The tool-following**: a local mid-size model navigates the tool catalog by the
   schemas alone;
2. **The token economy**: the tokens per question vs the v1's ~35k dump;
3. **The tool-choice correctness**: search vs read vs write — did the model pick the
   right one per the question?

## Acceptance

- [ ] The harness runs the full loop against the llama.cpp --jinja.
- [ ] The three-question eval: the lookup, the search, the write — the tool choices
      correct, the answers cite the found notes.
- [ ] The token count per question ≤ 10% of the v1's prefill.
- [ ] The fallback documented if the tool-following fails (the v1 dump stays).

Estimate: ~1 session.

## The tag round (2026-12-12, feature/memory-tags)

The harness v3 rewritten for the MemoryEntry schema (the memory base ≠ the tm base):
memory_tags → GET /tags (the sidecar's facet map), memory_search → GET /query?tags=
(the indexed ANY filter) + the client text pass, with the honest «(all — the full
scan)» label when no tags (the bare /query refuses without a seekable criterion —
the contract held at the harness level too), memory_read with the 8000-char limit
(the BODY_LIMIT lesson applied to our own tool), memory_write → the CSV «tags» field
(the string-list setter path — the field NAME is the schema's, not tagNames).

THE EVAL (3 questions against the enriched base, 79 notes, Qwen3.8-35B-A3B-Distill):
3/3 cited the right notes (xdstore-multiread-28 / xdstore-search-range-api /
xdstore-qwen-memory-experiment — the truncation lesson found through the tags = the
hardest case, the tail correction). The wall 25–46 s per question, the prompt
9.9–11.6k cumulative per question ≈ 3× under the v1's ~35k dump — and O(relevant)
not O(base): the dump doubles with the base, the tag retrieval reads only the 1–4
notes the question needs. The tool choice correct every round (the ANY-of tag
narrowing like «readerr,multiread,multithreads,mvcc» chosen by the model itself).

The engine-side finds fixed in the same round: the tagsOf/recordMap string-list
fallback (the flat schema has no getTagNames — the tag routes answered empty over
79 tagged notes; the resolved-object schema's getTagNames still wins), the health's
honest write label (WRITE UNLOCKED vs read-only — the stale label lied about the
unlocked endpoint). The write path proven live: POST /write → the journal fragment
on disk → the /query read-back → the delete clean. The tools suite 50/0/0.

THE BROWSER BRIDGE (scripts/qwen_memory_webui.py, :18097): llama-server's built-in
web UI has NO tool executor — the browser QWEN there = the bare base model (the
control-run behavior: the invented slugs, the hallucinated mechanisms). The webui =
the same memory-tools loop + a minimal chat page (the tool trace, the tokens and
the wall per answer, the Russian UI). The 8-round loop + the final no-tools call
when the model keeps digging past the budget (the standard harness trick). The live
demo: the Russian question → 6 tool rounds (id=58 + id=59 — the links-following) →
the verbatim-cited answer, 45 s, 15.4k prompt + 1.5k completion.

THE SECOND TOOL PAIR + THE SELF-CORRECTION (2026-12-12, the same branch): memory_recent(n)
(the freshness by the monotone id order — the created stamps stay empty on the HTTP
writes, the id = the honest proxy) + memory_update (the partial update via op=update;
THE GUARD = the author check: qwen corrects only the author=qwen notes, the foreign =
the honest refusal pointing at memory_write — the append-only discipline encoded in
the harness). THE SELF-CORRECTION EXPERIMENT PROVEN: QWEN read its own qwen-project-
in-my-words (128), ran 5 text searches, read 9 notes (incl. the SIBLING
xdstorage-project — the cross-workspace knowledge used live), updated its own note:
the fact-check table = 3 fixed (the seat with the verbatim quote, the mount
semantics, the honest Q2 = 0.5/2 first-pass history) + 2 claimed-fixed but SURVIVED
in the body (the ports 8080/18096 mix; the task-names-as-modules list, now decorated
with «Maven-реактор»). THE LESSON: the model's report ≠ the diff — verify the
artifact; the search surfaced the right rule note but the model didn't read it.
The cross-role correction written beside by zcode (id=132, the append-only flow
demonstrated). 144 s, 55.6k prompt over 6 rounds.

THE TASK GRAPH (2026-12-13, the owner's «references — возможностями нашего
хранилища»): the docs/tasks estate IN the shared base — TaskEntry (the nodes:
the slug with the name part — the 2.1.0 double-34; the typed TaskStatus + the
statusNote provenance apart; by_slug/by_train/by_status) + TaskLink (the edges:
the slug references, the ONE direction stored — the backlink = the by_to SEEK;
NOT an FK cascade — the edge = one small save; by_from/by_to = MULTIIDX 34 live).
TDD red→green: XdTaskGraphTest 3/3 (the node seeks, the edge both directions +
the enum round-trip, the supersedes payload). The importer (scripts/
tasks_import.py, the projection purity — the stale-delta deletion on the re-run):
174 nodes + 122 edges, 0 failures, 9 OPEN (the 2.3.0 open set exact) / 165 DONE.
The harness = EIGHT tools (+memory_tasks, +memory_links dir=to = the backlinks).
The traps filed in the round memory: the task frontmatter has NO closing fence
(the blank line ends it — the first import mis-parsed every status to the OPEN
default, the verify cell caught it); the declare-on-first-save schema seed =
one direct-open between the sidecar generations.

## References

- docs/tasks/2.3.0/30-qwen-memory-experiment.md — the v1 dump-and-ask (the baseline);
- scripts/qwen_memory_chat.py — the v1 harness;
- docs/AGENT-ACCESS-GUIDE.md § The memory pattern — the loop this tools round serves.
