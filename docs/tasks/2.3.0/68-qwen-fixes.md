---
title: "[2.3.0][QWENFIXES] The kb-improvements-proposal-qwen (id=2008) implementation — the write-path tags, the docWrite type/title, the shallow render Class#id, the label cleanup, the id=421 rewrite, the migration record"
labels: [2.3.0-train, tools, engine, docs]
status: done (2026-12-20) — see THE IMPLEMENTATION MAP + THE NOT-DOING LIST

---

## Source

`kb-improvements-proposal-qwen` (id=2008, QWEN, 2026-12-20) — 15 points in 6 groups.
The cross-check against the day's rounds: #4 (ECOSTAB) landed this morning, #6
(fts-rebuild + the machinery registry) landed in 65/67, #9-tools (the KB-era retry)
landed in 15465172. This round implements the genuinely-open remainder; the NOT-doing
list = the task's tail.

## THE IMPLEMENTATION MAP (the id=2008 points → the fates)

| QWEN # | The fate |
|---|---|
| 1 (the /write tag corruption) | **FIXED** — applyFields: the JSON List passes element-wise (no brackets); the String stays the CSV canon; **+ the live cleanup**: 23 records / 46 bracketed labels stripped (the fixed-window scan; 0 after) |
| 2 (docWrite type/title) | **FIXED** — type (the enum validation, the loud refusal naming the values) + title settable; NOTE/slug = the defaults |
| 3 (the author convention) | **VERIFIED-AS-CURRENT** — docWrite accepts the author; the convention = the guide text (the 421 rewrite carries it) |
| 4 (the restart invisibility) | **PARTLY LANDED** — ECOSTAB (the deep probes/zombie/quarantine) = this morning; **+ this round**: /tmp/xdstore-stack-state (the RESTARTING line at the launcher run) + AGENTS-GUIDE § 6b (the reconnect trap: wait 60s, reconnect, retry) |
| 5 (the IN USE wording) | **FIXED** — «expected while the sidecar is live» in the finding; the contract pin updated |
| 6 (the stale FTS entries) | **DONE in 67** — fts-rebuild ran; the 65 registry keeps the machinery out of the model |
| 7 (ProjectEntry common) | **NOT DONE — the owner's decision** (see the tail) |
| 8 (the formal count-pass) | **DONE** — the counts recorded: 428+181+576 migrated → 433/193/582 live (the KB-era deltas named); **+ the MIGRATION-RECORD note** (id=2013 migration-record-memory-to-document) |
| 9 (the Hi-Lo engine retry) | **NOT DONE — the filed engine round 62** (the separate hot-path session) |
| 10 (ProjectEntry «common» not findable) | **NOT DONE — the API design choice** (/list vs /read-by-title vs the string-id range = the surface design needs the owner's ear; filed in the proposal) |
| 11 (the FTS class drill) | **DONE** — AGENTS-GUIDE § 6b |
| 12 (the Class@hash render) | **FIXED** — nestedId: unwrap-first (the wrapper's own field slot = null was the noise), the delegate carries the id → Class#id |
| 13 (the stale id=421 guide) | **FIXED** — the v2 body (the KB model, the cycle, the classes-under-search, the write gates, the id zones, the caution signals); the rewrite = the maintenance main (XdKbGuide421Rewrite, the backfill-main precedent) |
| 14 (the MIGRATION-RECORD) | **DONE** — id=2013 |
| 15 (the bracket labels) | **DONE** — the part of #1's cleanup |

## THE NOT-DOING LIST (the owner's ask)

1. **#7 — the ProjectEntry «common» fill/split**: the directives/title of the umbrella
   project = THE OWNER'S VOICE — I cannot author them. The split (xdstorage-engine /
   qwen-experiments / kb-ops) = the taxonomy decision affecting every future record.
2. **#9 — the engine id-allocator retry**: the hot allocator path = the dedicated
   engine session with the concurrency pins (the task 62 = filed); squeezing it into
   this tools/docs round = the risk without the review.
3. **#10 — the ProjectEntry discoverability API**: the three candidate shapes (/list,
   /read-by-title, the string-id range) = the surface design choice; picking one
   unilaterally = the API commitment. The workaround exists (the unfiltered /search).
4. **The full ≤25-words sweep** (57's deferred depth) — unchanged: the editor pass on
   its own session.
