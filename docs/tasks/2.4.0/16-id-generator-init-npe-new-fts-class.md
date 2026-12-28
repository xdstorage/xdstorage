---
title: "[2.4.0][ENGINE] The id-generator init NPE on the first typed save of a new-FTS-index class on an existing base"
labels: [2.4.0-train, P1, engine, known-issue]
status: RESOLVED (2026-12-28) — the engine root fixed in 0c0d64ca (the tolerant fillCache + the occupancy-verified allocation, the incident pins); the read-surface facets closed by the export-import full rebuild; the LAST facet (6, the searchText mirror gap + the fts-rebuild documents=0) closed by the tombstone-count fix + the mirror-resync rebuild pass (the same day, see the resolution below)
---

## The symptom

The FIRST typed save of a class carrying a **new** `@XdStorageFullTextSearchField`
index (a fresh FTS index name not yet built on this base) fails loudly:

```
XdStorageException: Критический сбой генерации первичного ключа для класса
io.github.xdstorage.btree.XdStorageBTreeNode
  at XdStorageDefaultIdGenerator.generate
  at XdStorageAbstractResource.insertReference → XdStorage.save
  at XdStorageBTree.createRoot → doInsert → insert
  at XdStorageSearchIndexResource.insert → XdStorageSearchManager.insert
Caused by: NullPointerException
  at ConcurrentHashMap.putVal / putIfAbsent
  at XdStorageResourceCache.fillCache (fillCache:384)
  at XdStorageResource.prepare (prepare:515)
  at XdStorageAbstractResourcesManager.internalLockResource
  at XdStorageLongIdGenerator.initIdentifiers lambda (FutureTask worker)
```

The chain: the id-generator's **parallel Hi-Lo initialization**
(`initIdentifiers` → the `FutureTask` workers) locks the structure resource for
the B-tree internal class, `prepare` fills the resource cache, and `fillCache`
puts a **null** into the `ConcurrentHashMap` — the NPE kills the worker, the
save dies with the «critical id generation failure».

## The evidence (2026-12-28, the base senior-java)

- The repro = a typed save of `io.github.xdstorage.model.AgentInterOpLogEntry`
  (the FTS field `nodes`, index `agent_work_memory` — the NEW index name) via a
  plain `XdStorageProvider.newOrGetFileStorage` open, the base quiet (the
  sidecar stopped, the process-death polled).
- **Deterministic: 3 of 3 runs** fail with the identical stack.
- The throwaway EMPTY base = the same save **succeeds** (the MCP interop
  verification earlier the same day) — the trigger = the EXISTING big base
  (the senior-java estate: the FTS built, the B-trees populated).
- A non-FTS-class typed save on the same base succeeds (the task-manager
  `taskmgr.model.Task`, the same day).

## The related anomaly (the same neighborhood — the allocator/structure init)

The task-manager's FIRST `add` after a sidecar stop refused with
**first-committer-wins on `XdStorageBTreeNode` id 101**
(«concurrent modification one object»), the retry in a fresh process succeeded.
Single process, sequential ops — the "concurrent" label = suspicious; recorded
as the same structure-resource/allocator-init neighborhood, not yet bisected.

## The impact

- The interop surface (AgentInterOpLogEntry / AgentInterOpMemoryEntry) cannot be
  seeded on existing bases → the MCP interop tools stay blocked behind the trust
  gate on those bases (the generic /write refuses the undeclared; the MCP relay
  forwards into the same gate).
- Any application adding a NEW FTS-indexed entity to an EXISTING base hits the
  same wall on its first save.

## The fix direction (the hypotheses, not yet bisected)

1. `initIdentifiers`' parallel workers vs `fillCache`: the null put = the
   resource prepared without its structure record (the ordering hole). Audit
   the init → prepare → fill sequence; guard + retry.
2. The FTS index creation builds a NEW B-tree root **during** the id-generator
   init of the SAME `XdStorageBTreeNode` structure class — the re-entrant
   lock/prepare loop. Possibly defer the FTS index build to the post-commit.
3. Cheap honest guard: `fillCache` skips the null resource + logs loudly
   (the symptom stop, not the cure — pair with 1/2).

## The repro sketch

The typed-save seeder shape (the tools jar on the classpath):

```java
IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
        "repro", args[0], 128, FilesFormat.YAML);
IXdStorageTransaction tx = s.beginTransaction(60_000L);
AgentInterOpLogEntry e = new AgentInterOpLogEntry();
e.setSlug("repro"); e.setAuthor("repro"); e.setMessage("npe hunt");
e.setCreated(java.time.LocalDateTime.now());
s.save(e, tx);            // ← NPE here on an existing base with the built FTS
s.commitTransaction(tx);
```

## THE INCIDENT EXPANSION (2026-12-28, the live senior-java load — the task grew)

While loading 8 books through the sidecar on the RESTARTED engine, three new
facets surfaced — the same id/structure-init neighborhood, now with data damage:

1. **The allocator is blind to the journal-era ids on a fresh process.** The
   Hi-Lo block starts fresh; the collision-aware check sees the FRAGMENTS only.
   The new `DocumentParagraphEntry` allocations (102, 109) landed on the ids
   ALREADY OWNED by the walls/flanagan paragraphs (the journal-era, not folded).
   The AutoSave cascade UPSERT = the last write wins → **two documents lost
   their bodies** (walls-spring-in-action #303 → got the ousterhout text;
   flanagan-javascript-definitive #309 → got the kleppmann text).
2. **The repair = the folded fragments.** The originals survived in
   `data/DocumentParagraphEntry/DocumentParagraphEntry-1.yaml` (the fold
   pre-dated the damage); the restore = `/write op=update` on the paragraph
   records by explicit id. Both victims = RESTORED and verified.
3. **The cascade NPE = deterministic for the paragraph-collection update.**
   The typed-API surgery (load doc → setParagraphs(fresh) → update) fails with
   the SAME fillCache NPE (now on DocumentParagraphEntry), 5/5 runs, both
   configs (the default and daemonWorkerThreads). The direct save of the same
   class (the task-manager Task) sometimes passes — the ordering differs.
   The my-2-books texts = NOT restorable until this is fixed (preserved in the
   session record); the docs carry honest ⚠ descriptions meanwhile.
4. **The abandoned tx = the index/record divergence.** A mid-cascade NPE kills
   the process WITHOUT the clean rollback → the doc #2003 survived by record
   but lost its by_id index key («does not exists in index keys» — the
   id-path writes refuse while the reads/slug-path work). `rebuild-index`
   heals the search indexes (by_slug = 45 entries) but NOT the primary id
   structure («required index 'by_id' doesn't exist» = not a rebuildable
   search index). The expected healer = the next checkpoint/fold (the full
   re-materialization); not yet verified.

## The scope correction

The original title says «new-FTS-index class». The corrected trigger set:
ANY first-touch of a class's id-generation in a FRESH process on an EXISTING
big base can race the fillCache — the FTS index creation = one instance, the
AutoSave cascade paragraph insert = another, deterministic where the direct
save was a coin flip. The root = the id-gen init ↔ resource cache ordering,
NOT the FTS.

## The read-surface findings (2026-12-28, the post-incident audit)

5. **The read surfaces = the FOLDED view only.** While the new books sat in
   the per-class journal (the pre-fold state), `/range`, `/list`, `/recent`
   and `/labels` answered the PRE-LOAD picture (37 records; the 8 new = 2001+
   invisible) while the deep reads (`/read` by id, `/document` by slug) and
   the FTS saw everything (the fold-in-memory). After the engine restarts the
   startup recovery folded the journal — the same probes now answer 45/8/полка
   labels (the visibility HEALED by the fold). The facet = the design property
   to document honestly: the overview surfaces = the folded state; a fresh
   write is invisible to them until the next fold. Either fold more eagerly or
   teach the overview reads the fold-in-memory union.
6. **The searchText mirror gap on the same-batch writes.** The 8 books created
   via `docWrite` carry `searchText = NULL` — their BODIES are not body-search
   eligible (the hits resolve through the description/title/labels FTS fields
   only). `fts-status` counts 35 documents, not 45. The mirror is built by the
   update path or the fts-rebuild; the create path did not embed. Batch
   `fts-rebuild` = the fix candidate (after the engine fix, one maintenance
   pass).
7. **The by_id divergence survives the startup fold.** The doc 2003 = the
   record alive, the slug path fine, but the by_id key is still missing
   («does not exists in index keys» on the id-path writes) AFTER the restart
   folds. The primary id structure = not rebuilt by `rebuild-index` and not
   healed by the recovery fold = needs the explicit repair path or a real
   checkpoint.

## The ghost-zone facet (2026-12-28, the post-fix probing)

8. **The disk-index ghost keys veto the writes in the wounded id zone.** After
   all the fixes, a fresh docWrite landed cleanly on the new slugs (the ids
   402-404 = the counter path) but exhausted its id-retry loop in the 2036-2043
   zone (the eight candidates all vetoed by the id index; the reads answer
   «not found» — the fold view is clean, the DISK id index carries the phantom
   keys from the divergence era). One slug (shishov-async-1996) got its own
   ghost in by_slug from the partially-committed canary write. The recovery
   fold (the startup) and the explicit compact checkpoint did NOT heal the
   ghosts; the record 2003 keeps its wound too. The candidates: the true
   full rebuild (the export → the fresh folder → the import) or the
   ghost-aware repair command. Until then: the wounded id zone = avoid the
   2000-2099 DocumentEntry ids; the counter path (400s) = healthy.

## The docWrite id-strategy riddle (2026-12-28, the post-fix probing)

9. **The docWrite's id strategy = mixed and not fully understood.** The 8 books
    landed in the KB era (2001-2034) while the canaries/probes landed on the
    counter path (402-406); the canary #1 attempt exhausted its KB-era retries
    (the ids 2036-2043 = the ghost vetoes) and FAILED while the identical
    probe a few minutes later landed on 405. The strategy switch (when the
    KB era is attempted vs the counter, and why the exhaustion = fatal instead
    of the fallback) = undocumented behavior to pin and clarify. Until then:
    a docWrite failure with «retry N exhausted» = retry with a DIFFERENT slug
    (the failed attempt may leave the slug ghost in by_slug — the canary #1's
    slug shishov-async-1996 stayed vetoed).

## The honest boundaries

- Reproduced on the 2.3.0 line (the fresh .m2 install of 2026-12-28); the older
  versions not bisected.
- The dev-loop workaround today: seed the new-FTS classes on a FRESH base, or
  via the application's own write sequences before the base grows.

## THE RESOLUTION (2026-12-28, the final facet — the fts-rebuild documents=0 + the stale mirrors)

The last open item after the full rebuild round: `fts-rebuild` processed all
46 DocumentEntry records but `fts-status` reported **documents=0**, and the
new books' BODIES missed from the full-text search (the description/title/
labels answered). Two independent defects, both pinned red-before:

1. **THE COUNT (engine, `XdStorageFullTextSearchManager.countClassDocuments`):**
   the delta walk applied the tombstone filter to the DELTA's own postings.
   The tombstones strike the BASE side only (the search's `leafView` merges
   the delta postings unfiltered — the delta is the fresher truth); the
   update tombstones every old stem and re-embeds the SAME composite keys,
   so after any update every touched document's postings shadowed out of the
   count. The search was never wrong — only the report. Fix: the delta walk
   counts without the filter; the crash-window double dedups by the composite
   key. Pinned: `XdStorageDeltaSegmentPinTest.statusCountSurvivesTombstones`
   (red: expected 1 was 0 — the exact live symptom).

2. **THE MIRRORS (tools, `fts-rebuild`):** the rebuild re-embedded the STORED
   `searchText` values without re-running the entity's `syncSearchText()` —
   and the stored mirrors were stale (the bodies restored through the
   paragraph-record repair path that never re-syncs the owning doc). Worse,
   the NAIVE in-place sync inside the rebuild rebuilt the mirrors BODY-LESS:
   the rebuild's walk-load hands the record (the engine's SimpleWrapper)
   whose lazy paragraph collections materialize ONLY through the getters —
   and the rebuild loop touches none before the sync (the doc-update path
   stays healthy only because ITS unconditional `getParagraphs()` resolves
   the state first — the probe round proved both flows). Fix: the getter
   walk resolves the lazy state, then `syncSearchText()` runs write-through
   on the wrapped entity (`getWrappedObjectOrSameObject`); the update
   serializes the fresh mirror. Pinned red-before TWICE in
   `XdToolsFtsRebuildMirrorPinTest`: the rebuild pin (the body word expected
   1 was 0 — first with no sync at all, then with the naive in-place sync)
   and the doc-update mirror guard (the path stays healthy only while the
   unconditional getter precedes the sync).

   THE DIAGNOSIS FOOTNOTE (honest): the intermediate theory — «the inherited
   sync writes the wrapper's own field copy which the persist never reads» —
   was WRONG, an artifact of reading the probe output through a grep that
   ate the continuation lines of the multi-line mirror prints (the same
   trap bit twice this session). The real ordering is the one above: the
   LAZY COLLECTION RESOLUTION is the whole story.

**THE LIVE PASS (the maintenance window):** the sidecar :18100 + the MCP leg
:9912 stopped (the supervisor killed first — it respawns in 2s), the rebuild
ran 46 records / 0 skips / documents=53 (was 0), the chain restarted in the
same shapes. The live verification: `fts-status` = 53; «неясность» (the
ousterhout body-only word) = 1 hit bodyChars 2712; «кодирован» (kleppmann) =
preserved; the MCP chain = 25 tools end-to-end through the CORS bridge
:9913. The tools jar + the .m2 engine rebuilt to 2.3.0 before the pass.

The gate: engine 2363/0/0/16, tools 116/0, both `-Prelease javadoc:jar`
clean (failOnWarnings=true).
