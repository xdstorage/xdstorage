---
title: "[2.2.0][TRUSTBDY] Opening a foreign data folder instantiates attacker-named classes: the trust boundary + the whitelist decision"
labels: [2.2.0-train, P2, security, design]
status: done (2026-12-03, the agent line: 83fd546 — the entity-resolution gate (the registered-folder classes only, the loud named refusal, the allowForeignClasses opt-out); the pins 2/2 (red-before: the foreign class resolved and instantiated silently); the estate 36/0f/0e; the read-only inspection instantiates NOTHING — no gate needed there)
---

## Summary

Class names are read FROM the data files and instantiated reflectively — no whitelist,
no confinement (the YAML reader's `newInstance` path; `XdStorageDefaultObjectsReader`
line 525 for XML). Combined with the XXE surface (task 36) the self-authored evaluation's
verdict stands: opening a folder created by another application is unsafe, while the
README markets exactly that workflow (git-committed folders, `cp -r` backups). The
project needs an explicit trust-boundary statement and a real mitigation.

## Why

- "Treat a data folder as code" is a true statement nobody can find in the docs today —
  the README's git-friendly positioning makes it a LOAD-BEARING omission.
- The mitigation is cheap because the registry already exists:
  `XdStorageClassMetadataRegistry` knows every registered entity class — a reader-side
  check against it is a one-gate design, not a security framework.

## Scope

1. The design round: (a) the documented trust boundary (README/GUIDE/EMBEDDING: what is
   safe to open, what is not); (b) the whitelist option — default = registered-classes-
   only at read time, the config escape hatch for deliberate foreign-folder reads;
   (c) the refusal posture per task 02 (LOUD, named, with the offending class name).
2. The thin implementation behind the default-on check + the config opt-out.
3. The pin: a data folder referencing an unregistered class reads loudly (the repro);
   the legitimate reopen estate green ×3.
4. The docs: the security note lands in the three consumer documents.

## Out of scope

The XXE fix (task 36); any sandboxing beyond the whitelist (a class that IS registered
but misbehaves is the application's own dependency — in scope of nothing here).

## Acceptance criteria

- [ ] The design note recorded (the decision: default whitelist on, the opt-out named).
- [ ] The foreign-class repro red-before / loud-after; the reopen estate ×3 green.
- [ ] README + GUIDE + EMBEDDING carry the trust-boundary statement.
- [ ] The quick-gate ×3 green.

Estimate: ~1–2 sessions (the design half + the thin check).

## References

- The self-authored evaluation 2026-11-23, §3.3.9 (the instantiation sites; the README
  contradiction)
- Task 36 XXE (the reader-hardening sibling — same trust boundary, the other half)
- Task 02 loud-failures (the refusal posture)

## STATUS (2026-12-03, closed)

83fd546 on feature/2.2.0-agent-line. The gate = `resolveTrusted` at 18 resolution sites
(the YAML block reader x5, the XML reader x13: the entity reads, the field frames, the
references, the array components, the containers — the R-43 fallback hands the container
gate naturally). THE TRUST SET = the opened folder's DECLARED classes: the data/ and
indexes/ directory names (every layout era) + the structure stems; set at every open,
the JVM-level last-open-wins. THE LESSON (the first draft failed): findLoadedClassByName
is a RESOLVER, not a membership test — the introspection cache falls through to the
loaders, so the draft passed StringBuilder; the folder-scoped set replaced it. The
allowance = the engine's on-disk type vocabulary (the primitives/boxes/String/Object/
Class/UUID/java.time — discovered by the estate integration, three iterations: Object =
the tree key form, Long = the id frames, Class = the Class-typed id frames). The pins:
XdStorageTrustBoundaryPinTest (the crafted java.lang.StringBuilder folder refuses
loudly NAMING the class; the opt-out reads past the gate). The estate: 36/0f/0e (the
golden 2.0.0 fixture, the compat matrices, MassFill, the naming/PWRLOSS families).
The docs: GUIDE § XdStorage as an agent memory store, EMBEDDING § Tooling, DECISION-GUIDE
the good-fits row, CHANGELOG §Added.

## THE REOPEN DEFECT (2026-12-03, the agent-line review; fixed on fix/trustbdy-embedded-types)

THE DEFECT: the folder an application just wrote REFUSED TO REOPEN whenever an entity
embedded a value object or an enum. `save` → `shutdown` → `open` → `load` failed with
"resource ... has an unreadable base file and its commit journal carries no recoverable
records" (XML, which has no journal: "error by reading resource"); two causes deeper sat
the gate's own refusal naming the application's class. On 41b61f8 (01.12) the same
scenario reads.

THE CAUSE: the trust set is the data/ and indexes/ DIRECTORY NAMES, and a value object or
an enum never owns a directory. The write session never met it: its reads answer from the
resource cache; the next session is the first to parse the records.

WHY THE ESTATE STAYED GREEN: every entity of the suite lives under `io.github.xdstorage.`
- the prefix `isEngineOwned` takes as the engine's own - so the gate never met an
application class there. The suite's embedded classes are exactly in the failing shape
(XdStar, XdSatellite, SearchEngineCrewMember: StoreWithParentObject with an id, written
inside the parent's file) and pass only because of that prefix. The pins below put their
probe entities into `app.trustprobe` for exactly that reason.

THE FIX:
1. The types an application class EMBEDS join the trust set with it: the closure of its
   instance fields' declared types, generics included (a value object, an enum, the
   element/key/value classes of collections and maps at any depth, array components), as
   EXACT FQCNs. The source is the class's own metadata - the application's code - never a
   name from the data file; an attacker gains nothing, every such type being reachable
   only through a class that already passed the gate.
2. The trust set is a concurrent set: the additions are atomic. The copy-on-write union it
   replaces could lose one of two concurrent first reads' names - harmless while only the
   open fed it, a false refusal once the closure does.
3. The refusal is its own type, `XdStorageTrustBoundaryException`, and the resource layer
   hands it to the caller as the TOP-LEVEL MESSAGE of the checked `XdStorageException`
   (the refusal as the cause): a security decision is not a torn base - no "unreadable
   base file" wording on top, no "recovering from the commit journal" WARN. It stays in
   the checked family on purpose. THE LESSON (the first cut flew bare, as a runtime
   exception): the read-failure handlers that mark a transaction - the search read,
   RBCAUSE - catch the checked family alone, and
   `XdStorageRollbackOnlyCauseTest.searchReadFailure_MarksWithNamedSite` went red in both
   gate runs: its corrupt fragment (`class: 'not a parseable graph'`) meets the gate
   before any parser.

THE PINS: `XdStorageTrustBoundaryEmbeddedTypesPinTest` (YAML and XML: save, shutdown,
reopen, load - the enum, the value object, the value object nested inside it, the list of
value objects, the value objects behind nested generics (a map of lists); red-before on
main 5a52efd in both formats) and the third test of
`XdStorageTrustBoundaryPinTest` (the refusal is the message the caller sees; red-before:
the "unreadable base file" wording on top).

NOT CLOSED BY THIS FIX - the maintainer's decisions, each verified on the fixed tree:
- A runtime SUBTYPE of a declared field type (a field declared as `Object`, an interface,
  an abstract class): its name is in no closure. The read refuses loudly and names it;
  `allowForeignClasses(true)` reads it. Before the gate landed such a field read fine -
  an explicit registration surface is the missing piece.
- The declared set is read from the folder being guarded: an EMPTY `data/StringBuilder/`
  directory makes the gate pass `java.lang.StringBuilder` (the simple-name suffix match).
  The anchor has to be something the folder cannot forge.
- The YAML containers reader (`XdStorageYamlBlockContainersReader`) resolves the
  collection class, the map class, the array component and the typed item classes through
  `resolveOrThrow`, outside the gate - "the containers" in the STATUS above is not what
  the code does. Verified with an instantiation canary: with every collection block's class
  token naming an undeclared class, its no-arg constructor ran 52 times and the read
  answered OK (the cast fallback took the wrong type in stride). The control - the same
  name as a record's own class token - is refused and the constructor never runs.
- The XML reader gates the container class, and the JDK container vocabulary is
  incomplete: `SIMPLE_SPELLINGS` names 12 container classes. A nested list whose runtime
  class is `java.util.Collections$SingletonList` (the first cut of the pin used it)
  refuses in XML, naming the class, and reads in YAML. Gating the YAML containers (the
  previous item) needs a wider allowance first - by type, a JDK Collection or Map, not by
  a list of names.

GATES OF THIS TREE (local, Windows 11, JDK 17): `mvn clean test -Pquick-gate` 1901 run, 0 failed, 0 errors, 10 skipped,
x2 consecutive, BUILD SUCCESS, checkstyle 0 violations - on the tree of the three code
commits, before the docs commit. The pins: 5/5 in each run. The integration flake
BTreeResourceCacheIntegrationTest.testIntegration_HeavyParallelLoad_NoDeadlocksOrTimeouts
went red once in the two runs of the first cut (the open FLAKY.md row); green x2 here.
The fork CI of the branch is linked in the PR.
