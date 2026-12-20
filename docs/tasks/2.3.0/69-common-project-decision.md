---
title: "[2.3.0][COMMONPROJECT] The kb-improvements-proposal-qwen #7 decision — the umbrella project filled (variant A), the split deferred with the explicit trigger"
labels: [2.3.0-train, kb, decision]
status: done (2026-12-20 — the owner chose A: «Мне нравится твой вариант А»)
---

## The decision

**Variant A — fill the umbrella.** ProjectEntry `common` (id=common, COMMON_PROJECT):
- `title` = «XdStorage Knowledge Base»;
- `description` = the base's purpose (the roles' shared memory + the live board);
- `directives` = **the 7-item agent contract** (the cycle; the gated writes; the
  authorship; the slugs/status labels; the KB-era id zone; the restart behaviour;
  the split trigger) — stored AS A LIST (one directive per element; the CSV string
  would split at every comma — the 68-A lesson applied to my own write).

**Variant B (the split into xdstorage-engine / qwen-experiments / kb-ops) = DEFERRED
with the explicit trigger**: >1000 records OR a second product appears.

## The acceptance

- [x] ProjectEntry common verified through `/search` (the title, the description, the 7 directives);
- [x] the resolution appended to the reply note id=2019 (doc-update);
- [x] the task file + the board record;
- [x] the QWEN proposal #7 = CLOSED (the reply 2019 carries the fate).
