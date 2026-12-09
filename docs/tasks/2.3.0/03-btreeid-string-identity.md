---
title: "[2.3.0][BTREEID] The BTreeId Class-object identity vs the persisted-id round-trip — a dual-classloader entity's search-tree lookup misses after the reopen (the BUG-B family; the structure records solved it with the FQCN string identity)"
labels: [2.3.0-train-train, engine, search, bug]
status: done (2026-12/06, feature/2.2.0-btreeid — pulled into the 2.2.0 release work by the maintainer's word «не хочу с таким багом релиз выпускать»; the name-based BTreeId identity landed; THE PREMISE CORRECTED: the filed "the reopen misses" repro = TWO test artifacts — see the resolution; the real cross-loader hazard was real and is now closed)
---

## Summary

A storage whose entity class was loaded through a CUSTOM CLASSLOADER (the dual-
classloader evolution harness — the same-FQCN v1/v2 classes) loses its search-tree
lookups across the reopen: the re-built tree FILES persist correctly (verified on
disk — `indexes/XdStorageBTree/XdStorageBTree-<Class>-<index>.yaml`, the key tree,
the node files), but the REOPEN's tree load answers null:

1. `XdStorageBTreeId` carries a `Class<?> cl` field and its `equals`/`hashCode`
   compare the Class objects — `Class.equals` is the loader-scoped identity.
2. The tree's id-index KEY is the serialized `XdStorageBTreeId`; the YAML round-trip
   resolves the `Class` field through a classloader that is not the one the live
   entity was loaded from (and the generated entity class is not on the default
   classpath at all) — the stored key never equals the live query key.
3. The lookup misses → `storage.load(XdStorageBTree.class, treeId, tx)` = null → the
   find/count treat the tree as absent → the reopened storage answers empty while the
   files sit intact on disk.

The exact same class of problem was already solved once for the structure records
(BUG-B: "the record identity is the FQCN, not the Class object" —
`XdStorageClassStructure.type` = the FQCN string).

## The design space (the round's input)

- **The string identity** (the BUG-B precedent): the persisted key form of
  `XdStorageBTreeId` becomes the FQCN + the tree name (the `cl` field stays as the
  live-side convenience or migrates to a `String className`); `equals`/`hashCode`
  compare the names. Every tree lookup site keeps its API — only the identity
  contract changes. The stored-id compatibility: the old storages' ids deserialize
  with whatever Class resolves (or null) — the name-based equals makes the lookup
  work for BOTH the old and the new key forms when the name resolves.
- The single-classloader storages (the entire test suite minus the evolution
  harnesses) are unaffected: the same Class object on both sides compares equal
  either way.
- The scan: every other Class-keyed persisted identity in the engine (the canonical
  instances registry, the naming service ids) needs the same audit — the
  TLAUDIT-style table (the field, the persisted form, the round-trip behavior).

## The resolution (2026-12/06, feature/2.2.0-btreeid)

### The premise correction (the honest record)

The filed repro (`reopenServesTheRebuiltIndex`) failed for TWO reasons that had
nothing to do with the engine:

1. **The reopen cell opened a DIFFERENT folder** ("re74-reopen2" instead of
   re-opening "re74-reopen") — an empty storage, trivially answering empty. The
   whole "the reopen misses" observation from the 74 round was that artifact.
2. **The two tests of the class shared ONE FQCN** — violating the BUG-A discipline
   (the per-scenario package). The static class-metadata registry returned the FIRST
   test's loader Class for the name, poisoning every later scenario's resolution
   (the flaky class-run reds, the single-run greens).

With the artifacts fixed (the same-folder reopen + the per-scenario package) the
isolated reopen scenario serves DETERMINISTICALLY (×4 greens).

### The real hazard, and what landed

The scenario the task described IS real in one shape: a storage reopened in the
same JVM where the entity class got reloaded through a NEW classloader (the app
redeploy, the plugin isolation). The ENGINE's reads stabilize through the static
class-metadata registry (the registry-first = the FIRST-loaded Class instance for
the FQCN — BUG-A's deliberate identity), so the engine-side key restoration stays
consistent. But the APP-side query identities (`new XdStorageBTreeId(theNewLoaderClass,
name)`) bypass the registry — with the OLD `equals`/`hashCode` comparing the
`Class` objects (the loader-scoped identity) such app-side lookups MISSED the
identities persisted through the previous loader while the files sat intact on
disk.

**The fix** (the BUG-B string identity, zero storage-format change — the YAML
already persists the class as its name):
- `XdStorageBTreeId.equals`/`hashCode` compare the entity class **NAME** (the FQCN)
  instead of the `Class` object; `toString` = null-safe (a restored identity whose
  Class did not resolve still renders).
- The migration story: none needed — the persisted form never carried the loader
  identity; the old storages' keys compare by name against both the live and the
  restored identities.

### The Class-keyed identity audit (the other sites)

| Site | The key | The verdict |
|---|---|---|
| `XdStorageClassMetadataRegistry` | the FQCN strings + the Class-object maps, the registry-first resolve | the identity STABILIZER — the same FQCN always resolves to one Class instance per JVM; deliberate (BUG-A) |
| `XdStorageClassStructure` (the persisted records) | the FQCN string (BUG-B) | ✓ |
| The canonical instances registry | the BTreeId keys | consistent under the name-based identity ✓ |
| The generated-wrapper caches (the codegen) | keyed by the `Class` object | per-loader by design (each loader's wrappers = its own classes); no persisted round-trip |
| The search index resource ids | the class NAME spellings | ✓ |

### The cross-process probe (the maintainer's follow-up: «сделай межпроцессорную пробу этой же задачей»)

The same-JVM reopen = covered above. The STRONGER cell = a **fresh JVM** (the real
multi-process story: the writer process exits, the reader process opens): the
persisted tree identities = the class-name strings, the fresh JVM resolves them
against ITS OWN entity Class (on its classpath), and the name-based compare makes
the whole flow serve — the counts, the direct tree load, the walk, and a write
cycle through the reader's own identity.

- `XdStorageBtreeIdCrossProcessMain` (the test-sources main, never matched by the
  surefire includes): opens the folder, asserts the counts (EQUALS/GTE), the load-all,
  the direct tree load + the walk, then the write cycle (the reader's own identity
  lands and is visible) — prints `[CP] OK`, exit 0; any failure = `[CP] FAIL`, exit 1.
- `XdStorageSearchReindexEndToEndTest.crossProcessReopenServesThroughFreshJvm`: the
  writer = the test JVM (the seeded index-annotated entity through the toolchain
  loader), the reader = `java -cp <testClasspath+entityDir> …Main <folder> <fqcn>`
  via the ProcessBuilder; asserts the exit 0 + the `[CP] OK` marker. Deterministic
  ×3.

### Acceptance criteria

- [x] The identity decision recorded (the name-based equals — the string-keyed
      semantic over the unchanged persisted form; the zero-migration story).
- [x] The implementation with the pin flipped green
      (`reopenServesTheRebuiltIndex` un-disabled: the seeding, the re-index, the
      reopen of the SAME folder, the finds — deterministic ×4).
- [x] The Class-keyed identity audit table (above).
- [x] The cross-process probe green (the fresh JVM serves the finds + the write
      cycle — the cell above).

Estimate: 1–2 sessions.

## References

- [../2.2.0/74-search-reindex-e2e-pin.md](../2.2.0/74-search-reindex-e2e-pin.md)
  (the four fixed layers + this filed fifth), `XdStorageBTreeId` (the identity), the
  BUG-B FQCN-identity precedent in `XdStorageStructureManager`.
