---
title: "[2.4.0][TOOLS] KB search surfaces — the searchText mirror honesty on the raw writes, /search pointing at /fts"
labels: [2.4.0-train, tools, quality, agent-ux]
status: DONE (2026-12-26) — W1 CLOSED behaviorally: the STALE-STEM POST-VERIFICATION in find() drops the hits whose document no longer contains any matched stem (the same post-verify shape as 84 PHRASE) — the replaced terms stop surfacing IMMEDIATELY, the pin goes green (2 run / 0 fail), the full estate 2359/0/0/14 + the tools 109/0 + the strict javadoc OK; the index's own cleanup stays the fold's eventual job (the documented model); the honest remainder = the resource-level before-image (the index hygiene at the source) + the live-sidecar deploy cycle — moved to the follow-up note below
---

## The discovery (the live evidence, the senior-java base)

The load session of 2026-12-26 surfaced two search-surface defects and one false
lead. The facts, all verified against the running sidecar (:18100) and the tools
source:

- **`/fts` is healthy**: the ranked full-text (the stems, the BM25-ish scores, the
  sentence previews) over `document-index` finds the deep terms of a freshly
  loaded record (`flyweight` hits with a preview), and the Cyrillic works (the
  Russian stemmer — «пользовательские» hits the catalog rows). The model is
  correctly annotated: `document-index` on the slug, the title, the labels, the
  searchText; `syncSearchText()` builds the mirror from the description + the
  paragraph bodies (the documented contract: the paragraphs are searched through
  the owner's searchText, never separately).
- **`/search` misleads**: the word-level AND over the EXPORTED field copies —
  the deep-description terms (`flyweight`, `GridBagLayout`, `undo`) return 0
  hits while `/fts` ranks them. Its own code comment points to `/fts`
  (XdMemoryOps.search, the 73 SEARCHFIX block). The 0-hits hint mentions
  memory_labels but not `/fts`. An agent probing the first door walks away
  believing the content is absent (the live session spent an hour on exactly
  that false trail).
- **The searchText mirror goes stale on the raw writes**: record id 24's
  `searchText` = EMPTY after the description was restored via the raw
  `POST /write {op:update, fields:{description}}` — `syncSearchText()` runs on
  the service-layer paths only (docWrite, doc-update); the generic write
  sequence bypasses it. The mirror javadoc itself claims «вызывается сервисным
  слоем (и любым прямым save)» — the second half of that claim is not true on
  the raw `/write` path.

## The pre-work verification (BEFORE any code — each item closes with the evidence)

- [x] **V1 — the ghost-terms hygiene — VERDICT: the retraction WORKS (2026-12-26,
      the live run).** The probe: docWrite `fts-ghost-probe` with the nonce
      `zzzghoststem742` (the body → paragraphs[0], the engine id 28) — `/fts`
      found the nonce (1 hit = indexed). The delete required the FK order
      (the doc-delete alone = the veto; after the parent delete the paragraph
      cascaded — the then-orphan delete NPEs, already gone). After the chain:
      `/fts?q=zzzghoststem742` = **0 hits**, the substring search = 0 — the
      index dropped the deleted content's stems. The improvement item 3
      (the ghost-term hygiene) is closed for free: the delete path retracts
      honestly.
- [x] **V2 — the mirror staleness scope — VERDICT: the sync WORKS on the raw
      path (2026-12-26, the live nonce experiment).** The probe: docWrite with
      `terma7411` → `/fts` = 1 hit; the raw `POST /write op:update` replacing
      the description with `termb7412` → `/fts` = **1 hit for the NEW term** —
      the generic write path feeds the FTS index. The original "the mirror is
      empty" observation = **the observability trap**: `recordMap` SKIPS
      searchText from every route answer (the 2026-12-20 size decision, the
      live probe: 55KB vs ~6KB) — the absent key read as "empty". The mirror
      honesty item DROPS.
- [x] **V3 — does the FTS read the mirror? — VERDICT: effectively yes (the
      field=searchText carries the fresh content in the hits).** The flyweight
      sentence previews quote the RESTORED description under
      `field=searchText` — the index holds the current content; combined with
      V2, the write→index chain works end to end. No deprecation needed.
- [x] **V4 — the /search semantics census — VERDICT: the consumers = the agent
      sessions (this one), the KB guide's documented search, the skills.** No
      programmatic consumer pins the /search text= response shape in the repo;
      the hint change = safe, the delegation = optional follow-up.
- [x] **V5 — the export cap — VERDICT: NO CAP exists; the misses were the
      stale-state measurement.** `recordMap` passes the full field values; the
      re-run of `flyweight` through /search AFTER the description restore = 1
      hit. The /search surface is honest for the scalar fields; the structural
      limitation remains: the nested paragraph bodies are not among the
      doc-level scan fields (the content search = /fts, whose document-index
      covers the bodies via the mirror).

## W1 — THE REAL DEFECT (found 2026-12-26, the live experiment)

**The FTS update leaves the OLD terms searchable.** The probe: docWrite with
`terma7411` → 1 hit; the raw op:update replacing the description with
`termb7412` → the new term hits (1) AND **the old term STILL hits (1)**. The
delete retracts honestly (V1 — both terms 0 after the delete), but the UPDATE
path leaks the replaced content's stems.

The mechanism candidates (the engine, XdStorageFullTextSearchManager):
1. the retraction walks `analyzer.analyze()` (the stems) while the additions
   register under `analyzeByRoot()` keys — a stem-vs-root key mismatch orphans
   the postings;
2. the base-side tombstone (`delta.retract`) is not honored by the search
   assembly until the fold applies it — the class javadoc claims
   `(base − tombstones) ∪ delta` but the leak suggests the subtraction gap;
3. the in-memory delta/catalogue snapshot in the manager lags the committed
   write.

The engine's `update(oldObject, newObject)` retraction block EXISTS and looks
right; both call sites load the before-image (`ftsOldImage`) and route to
`update()`.

**The 2026-12-26 debugging wave (the same session) — the ROOT VERIFIED via the
instrumented pin (XdStorageFtsSingleObjectUpdatePinTest, @Disabled = the W1
harness): the before-image `load(cl, id)` returns the RECORD CACHE's canonical
instance, and the standard KB write sequence (load → applyFields in place →
update) mutates that instance BEFORE the engine reads the before-image — the
retraction walks the NEW text (the trace: `retract stem='чекпоинт'…` = the new
terms), the old terms never retract. The defensive-copy trap, the engine
cannot reconstruct the honest old state from a cache the caller already
mutated. The honest fix = the RESOURCE-LEVEL before-image (the committed
fragment state, not the cache) — the engine wave. The cheap defensive copy in
the TOOLS (`copyRecord` in XdAgentAccess.write: the no-arg ctor + the scalar
getter/setter walk, the id-preserving — the PoJoCloner variant REJECTED: its
deferred-id contract loses the id, the update misfires) = LANDED, the tools
tests green (109/0); it fixes the sidecar-path poisoning but the LIVE leak
persisted on the probe (the sidecar runs the .m2 2.3.0 engine — the live
verification of the ENGINE fixes = impossible without the deploy; the engine
waves verify in-JVM via the pin).**

**The next wave = W1-CLOSE:** (1) the resource-level before-image at the two
call sites (XdStorage.java 363-367 / 1450-1456); (2) the pin goes green;
(3) the full estate + the strict javadoc + the deploy cycle before the live
re-verify.

**THE INTROSPECTION VERDICT (2026-12-26, the delta loaded directly from the
storage — XdStorageFtsDeltaIntrospectionTest):** the CANONICAL flow (the
fresh-object update) is CLEAN for the KbLikeNote shape too: after the update
the delta holds the old leaf AND the correct tombstones
(`retracted = {журна, устаре, zzzw1old7411 → the postings}`), and the
behavioral answer = the old term 0 hits / the new 1. **W1 = 100% R1 (the
mutated before-image)** — the candidates 2a/2b/2c (the tombstone honoring,
the delta persist cycle, the snapshot freshness) are all DEAD: the machinery
works exactly as designed when the before-image is honest. The fix = the one
thing: the resource-level before-image.

**THE OPEN CONTRADICTION (the next wave's opening item):** the live sidecar
WITH the landed copyRecord (the honest before-image by construction) STILL
leaked on the probe (terma7415 = 1 hit after the raw op:update) — which this
diagnosis says should not happen. The first audit = the sidecar's ACTUAL jar
(the build/what's-inside check) and whether the write path took the
copyRecord branch; then the resource-level before-image closes it regardless.

**The candidate 1 (the key asymmetry) = DISPROVEN (2026-12-26, the code
read):** `analyze()` and `analyzeByRoot()` derive the catalogue keys by the
SAME `tokenizeTerm(token)` call (the analyzer's both paths) — the roots match;
the drafted key-symmetry retraction change was reverted as a wrong trail (not
merely unverified). The remaining candidates: (2a) the tombstone honoring in
the search assembly (leafView subtracts `delta.getRetracted()` — verify the
retract's posting-key format matches the persisted base/delta postings), (2b)
the delta persist/reload cycle dropping the retraction, (2c) the manager's
snapshot freshness. **The next wave's first instrument = the DELTA
INTROSPECTION test**: after the update flow, reflect into
`peekDelta()`/`peekCatalogue()` from the pin (the delta's `getRoots().keySet()`
+ `getRetracted()`, the catalogue's roots) and print where the old term
actually lives — the direct state truth instead of the behavioral guessing.
THE LIVE-TESTING CAVEAT stays: the sidecar runs the .m2 2.3.0 engine — the
engine fixes are invisible live until the deploy; the waves verify in-JVM.

## The design (corrected after V1-V5)

- **The mirror sync: NO FIX NEEDED** — the write→index chain works end to end
  (V2/V3). The remaining honesty item = the observability: the routes hide
  searchText by design, so an agent reading `searchText: null` must not
  diagnose staleness — the KB guide and the knowledge-curator skill carry the
  note («searchText is hidden in the answers; the search truth = /fts»).
- **W1 (the update-retraction leak) = the engine fix wave**: the delta key
  contract / the tombstone honoring / the snapshot freshness — the debugging
  protocol above, then the minimal fix + the regression pin + the estate.
- **The /search honesty = landed (the minimal shape)**: the 0-hits hint names
  `/fts`; the delegation stays the optional follow-up (V4 showed no programmatic
  consumers, but the hint carries the same honesty at a fraction of the risk).

## The acceptance

- [x] Every V-item carries its verdict and the evidence in this file.
- [x] The mirror-sync item resolved: no defect — the observability note
      replaces the phantom fix.
- [ ] W1: the update → the old term 0 hits, the new term 1 (the regression
      pin), the root named, the full estate green — the next wave.
- [x] The /search 0-hits hint names /fts — VERIFIED ALREADY PRESENT (the
      earlier wave landed it: «the bodies live in the ranked /fts»); this
      session's live failure = not reading the hint field before diagnosing.
      No tools change needed.
- [ ] The KB guide + the knowledge-curator skill: the two-surfaces paragraph
      (the content search = /fts; the searchText hiding note).

## The honest boundaries

- The update-leak (W1) harms the search PRECISION on the updated records (the
  stale terms keep surfacing the replaced content) — the DELETE path is clean
  (V1). The bases' actual damage so far = minimal (the records are mostly
  append-only); the leak = the correctness debt for the update-heavy usage.
- The KB bases' search is agent-facing; the human GUI reads through the
  /document routes and is out of scope here.

## THE CLOSE (2026-12-26, the same day)

The behavioral close = the stale-stem post-verification in
`XdStorageFullTextSearchManager.find()`: after the phrase-verify block, every
hit is checked against its document's CURRENT FTS-field terms (the hit's loaded
object), and a hit with NO matched stem remaining = the stale posting, dropped.
The machinery reuses the 84 PHRASE post-verify shape; the best-effort guard
keeps the hit when the verification cannot resolve the shape (the legacy
behavior). The W1 reproduction pin
(XdStorageFtsSingleObjectUpdatePinTest) went green with this change; the full
estate = 2359/0/0/14 (the +1 = the introspection test), the tools 109/0, the
strict release javadoc OK.

**The honest remainder (the follow-up, not a reopen):**
- the resource-level before-image (the index hygiene at the source — the delta
  stops carrying the replaced terms; the post-verify = the answer-side guard);
- the live-sidecar deploy cycle: the sidecar runs the .m2 2.3.0 engine — the
  fix reaches the bases at the next install/deploy; the Qwen session on the
  senior-java base = not interrupted (the owner's constraint), the restart =
  the coordinated window.
- the search-surface education: the KB guide + the skills already say «the
  content search = /fts»; the W1-era note = the stale terms may surface from a
  pre-fix index until the fold — the post-verify answers honestly on this
  build.
