---
title: "[2.3.0][SEARCHFIX] The QWEN addendum workarounds eliminated — the composite posting key, the exited-class strip, the word-level search"
labels: [2.3.0-train, engine, fts, tools]
status: done (2026-12-21; the FULL GATES GREEN the same day: the engine 2319/0/0, the tools 99/0/0 — REVISED by the 2026-12-21 revision; the live repair = fts-rebuild done, the shells 397/901 dead, id=421 restored) — the pin 1/0, the FTS family green, the Surfaces 3/0
---

## The why

The QWEN proposal (id=2008 in the KB base) closed 19/19, but its addendum named
two documented workarounds — the behaviors the agents must route around by
convention:

- **#16**: the paragraph-class FTS search answered the shell cards (score=0.0,
  the words empty — the live probe: DocumentParagraphEntry ids 397/901);
  the workaround = «search DocumentEntry instead» (the searchText mirror);
- **#18**: the memory_search multi-word text matched as ONE substring —
  «prompt sidebatch» answered 0 while each word alone found its records
  (3 and 7); the workaround = «search the words one by one».

The owner's directive: eliminate the workarounds («давай избавимся от
воркэроундов… или похлеще чего нужно делать?»). The answer: похлеще — the
probe-driven diagnosis surfaced a THIRD, deeper defect behind #16.

## The diagnosis journey (the probes, not the armchair)

1. The live probe reproduced BOTH workarounds (the shells; the multi-word
   zero). `fts-status` answered MISSING/0 for the same class honestly — the
   engine KNEW the class exited FTS, the search did not.
2. The first pin run (the injected stale posting) FAILED from the other side:
   the indexed class lost its own hit. The persisted-catalogue probe showed the
   root holding ONLY the injected posting.
3. The shape: both records carried id 777 (the id spaces are PER-CLASS — each
   allocator counts from its own zero), and the leaf's documents map keyed by
   the BARE id → the second class's posting silently REPLACED the first. The
   67 round fixed the search-time collector merge (class#id) but the leaf map
   itself collided — one defect layer deeper than the addendum named.

## The implementation

Engine (`XdStorageStringTermsLeaf` + `XdStorageFullTextSearchManager`):

- **THE COMPOSITE POSTING KEY** `class#id` everywhere: `addDocument` writes it
  (`postingKey(entityFqcn, objectId)`), the search reader splits it
  (`postingId` — the id after the first '#'; the legacy bare-id keys of the
  pre-73 catalogues resolve as the whole key), both retraction sites
  (`update`/`delete`) remove by it (`removeDocument(fqcn, objectId)` with the
  precise legacy bare-key fallback — the same document's pre-73 entry). The
  rebuild inherits the fix (it walks `update()`).
- **THE EXITED-CLASS STRIP** at the load-at-open: the postings whose class
  RESOLVES on the classpath but carries no `@XdStorageFullTextSearchField`
  fields drop before the catalogue is published (the WARN log names the class
  and the count); the next catalogue save persists the stripped graph. The
  UNRESOLVABLE class names stay (the tolerant reader governs; fts-rebuild
  heals those) — the resolved-but-not-FTS class is the definitive exited
  signal.
- **THE QUERY-TIME GUARD**: the class-scoped `find` names the honest zero for
  a class without FTS fields before the catalogue walk (the metadata
  derivation failure = the legacy path decides).

Tools:

- **`XdMemoryOps.search`**: the multi-word text = the WORD-LEVEL AND over the
  concatenated fields (a word may land in any of the fields; every word must
  appear); the answer carries `mode: and-of-words|substring`; the zero-hit
  hint points at /fts for the ranked full-body search.
- **`XdAgentAccess.fullTextSearch`**: the zero for a class without FTS fields
  names the real cause (the owner/mirror class carries the searchable text —
  DocumentEntry.searchText mirrors the paragraph bodies), not the generic
  spelling advice.

## The acceptance

- [x] **THE PIN** `XdStorageFullTextExitedClassStripPinTest` 1/0: the same-id
      777 shape (the collision) — both postings coexist under the composite
      keys; the injected stale posting strips at the cold open and stays
      stripped after the next FTS write (the persisted-catalogue assertion);
      the guard answers the honest zero on every open; the indexed class keeps
      both documents;
- [x] the FTS family 54/0/0 (the write cycle, the card, the phase-2, the typo,
      the BK-tree, the scope, the round-trip — all on the composite keys);
- [x] the Surfaces 3/0 (the cross-field word-AND finds; the AND narrowing
      holds; the single word keeps the substring shape; the modes named);
- [ ] the full engine gate (running);
- [ ] the full tools gate (running);
- [ ] the live base: `fts-rebuild` re-keys the catalogue composite + the strip
      cleans the paragraph shells (397/901) — after the jar refresh.

## The notes

- The bare-id collision explains the live base's arithmetic: the paragraph
  postings (397/901) survived on the roots where no DOCUMENT with the same id
  contested them — the contested roots had already lost the document postings
  silently. `fts-rebuild` restores both under the composite keys.
- The posting-key format change touches the persisted catalogue document only
  (the leaves inside); the record files are untouched. The upgrade window:
  the legacy bare keys resolve through the reader fallback until the rebuild.
