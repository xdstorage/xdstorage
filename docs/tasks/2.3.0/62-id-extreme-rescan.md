---
title: "[2.3.0][IDEXTREME] The engine id-allocator: the exhausted-retry rescan — the stale-counter rewind self-heals in the engine (the manual burn retired)"
labels: [2.3.0-train, engine, id-generation]
status: done (2026-12-20) — see THE ACCEPTANCE; the QWEN #9 hypothesis «the engine retry is missing» was HALF-STALE — the retry existed since 47, the missing piece was the exhausted-retry rescan
---

## The finding (the QWEN #9 + the live run)

The live shape: the first auto write after the migration = «id is exists»; the manual
burn needed 4+ attempts. The QWEN hypothesis «the engine retry is missing» = HALF-STALE:
the save-path retry EXISTED since the 47 round (the bound 5, the collision families
«is exists»/«concurrent modification»/«double insert», the regenerate via the id
generator). **The missing piece = the exhausted-retry behaviour**: on a dense legacy
base 5 CONSECUTIVE free ids are rare — the retries burn 101..105 against the occupied
101..106 head and throw anyway.

## The fix (the existing self-healing machinery, engaged)

- **IXdStorageIdGenerator.rescanAfterCollisions(Class)** — the default no-op (the
  additive contract); **the Long generator overrides**: flips the class into the
  occupied-probe scan branch (the machinery the import-shape classes have from the
  first allocation — the probe walks forward from the counter, the re-entrant-safe
  load, the 1M guard) and lands the first free id;
- **the save path**: the retry bound 5 → 6; at the attempt 5 (the collisions
  exhausted) the generator rescans — the 6th generate() lands past the occupied head;
  the scan mode persists for the open lifetime (the same behaviour the import-shape
  classes have);
- **the honest gates kept**: the explicit ids still veto (the autoId gate), the
  SingleObject policy keeps the no-retry shape (the references-entry re-run hazard —
  documented in the branch comment), the Integer twin = the no-op (no scan machinery —
  the honest javadoc).

## The pin

`XdStorageIdExtremeRescanPinTest` 1/0 — crafts the exact live shape: the fresh base
(the counter record = 100 from the first auto save) → the explicit ids 101..106 occupy
the head above the counter → close → reopen (the counter = 100, the occupied =
101..106) → the AUTO save: pre-fix = the throw after 5 collisions; post-fix = lands
107, the next autos continue 108+, the healed record reloads. **The pin ALSO caught
the fixture lesson: the retry lives in the StoreAsClassObjects branch only — the
SingleObject fixture silently bypassed it.**
