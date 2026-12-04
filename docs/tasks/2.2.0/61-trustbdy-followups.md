---
title: "[2.2.0][TRUSTBDY2] The trust-gate follow-ups from PR 135: the YAML containers bypass the gate (security), the forgeable declared-set anchor, the runtime-subtype registration, the XML vocabulary"
labels: [2.2.0-train, P1, engine, security]
status: done (2026-12-04: PR 135 merged 9d6423e (the prerequisite); all four findings implemented + pinned on feature/2.2.0-trustbdy2; the gates ×3 green)
---

## Summary

PR 135 (the friend/lexxrz-code) fixes the embedded-types reopen defect (the trust set
from the directory walk cannot see the enums/the value objects behind generics — the
defect reproduced on main by the review probe: the save→reopen refused with the
`TRUST BOUNDARY: ... 'app.trustprobe.XdTrustProbeState' NOT declared`; the identical
probe on the PR branch loads the full graph). The PR's tail carries FOUR VERIFIED
follow-up findings (each proven on the fixed tree by the friend) — this task owns them
as one security/design round. THE IPO BAR: the trust gate is the agent-store's security
story; a bypass in it is the announcement's liability.

## The four findings (the friend's wording, each verified)

1. **The YAML containers bypass the gate (SECURITY)**: `XdStorageYamlBlockContainersReader`
   resolves the collection class, the map class, the array component and the typed item
   classes through `resolveOrThrow` OUTSIDE the gate. Verified with the instantiation
   canary: the collection blocks' class tokens naming an UNDECLARED class → its no-arg
   constructor ran 52 times and the read answered OK. The control: the same name as a
   record's own class token is refused. THE FIX: gate the container-class tokens (needs
   finding 4's type-based allowance first).
2. **The declared-set anchor is forgeable (SECURITY)**: an EMPTY `data/StringBuilder/`
   directory makes the gate pass `java.lang.StringBuilder` (the simple-name suffix
   match). THE ANCHOR must be something the folder cannot forge (the engine vocabulary
   + the registered set; the folder-supplied dir names alone are not an anchor).
3. **The runtime SUBTYPE of a declared field type** (a field declared `Object`/an
   interface/an abstract class): its name is in no closure → the loud refusal names it;
   `allowForeignClasses(true)` reads it. Before the gate such fields read fine → **an
   explicit registration surface is the missing design piece** (the API/config for
   "this application additionally trusts these types").
4. **The XML container vocabulary is incomplete**: `SIMPLE_SPELLINGS` names 12 container
   classes; `Collections$SingletonList` refuses in XML while reading in YAML — the
   format-inconsistent behavior. The fix rides finding 1 (the type-based JDK allowance:
   «is a JDK Collection/Map» by type, not by the name list).

## Scope

1. MERGE PR 135 (the review verdict: the fix real, needed, verified; 0 merge conflicts;
   the fork CI green). This task starts AFTER the merge.
2. The design note: the type-based JDK-container allowance (1+4), the anchor hardening
   (2 — the options: the engine-vocabulary set + the registered-classes set + the
   structural markers the engine writes itself, NOT the dir names alone), the subtype
   registration surface (3 — the API/config shape).
3. The implementation + the pins: the canary test (the undeclared container classes
   never instantiate — the friend's canary becomes the red/green pin), the forged-dir
   test (the empty data/StringBuilder/ no longer whitelists StringBuilder), the subtype
   pin (the registered-subtype reads; the unregistered refuses), the XML/YAML
   consistency pins (SingletonList both formats).
4. The EMBEDDING trust-model section rewritten (the task-58 guide consumes it).

## Out of scope

The policy questions beyond the four findings; the performance (the gate cost — the
canary shows it is already cheap); the allowForeignClasses semantics (landed, stays).

## Acceptance criteria

- [x] PR 135 merged (the prerequisite — 9d6423e, found already merged on main).
- [x] The canary pin green (no undeclared class instantiates through the containers —
      the counting canary's constructor delta == 0; red-before: the load served and the
      constructor ran, the friend's exact shape reproduced).
- [x] The forgeable-anchor pin green (the empty forged dir does not whitelist — red-before:
      the record loaded under the forged claim).
- [x] The subtype registration surface landed + pinned (`XdStorageConfig.Builder
      .trustedClasses(Class<?>...)` + the Collection overload, fed at the open); the
      XML/YAML consistency pinned (`Collections$SingletonList` both formats — the XML
      half red-before).
- [x] The full suite ×3 + the doc-contract green (the trust family 12/12 + the gates).

Estimate: ~2–3 sessions (the security design round + the implementation).

## References

- PR 135 (4 commits: 5010418/f9f8506/60fc4c5/3fec819; the fork CI green; the review
  probe 2026-12-03: red on main, green on the branch), task 37 (the gate's origin),
  task 58 (the guide consuming the trust model).

## THE DESIGN NOTE (2026-12-04, the implementation session — the state after PR 135 + the AGELIFE-57 fixes merged to main)

THE STARTING STATE: PR 135 merged (9d6423e) — the concurrent trust set, the
embedded-types closure (`trustEmbeddedTypesOf` hooked at `resolveTrusted`, the
EMBEDDED_TYPES_WALKED marker), the dedicated `XdStorageTrustBoundaryException` (the
refusal unmasked). The AGELIFE-57 named-closure fix merged via #136 (the
getClassInfo-hooked walk — the complementary trigger). The XML reader
(XdStorageDefaultObjectsReader) is ALREADY fully on `resolveTrusted`; the YAML
CONTAINERS reader is the remaining bypass.

### FIX 1+4 (one mechanism): the gated container resolution + the JDK-container TYPE allowance

All five resolution sites of `XdStorageYamlBlockContainersReader` (the enum class, the
collection class, the array component, the typed node target, the typed item target)
route through `resolveTrusted`. `resolveTrusted` restructures to RESOLVE FIRST, GATE
SECOND: the resolve is a name→Class LOAD only (`Class.forName(name, false, TCCL)` — no
static initializers, no instantiation; the registry-first identity order preserved) —
safe before the gate; everything that CONSTRUCTS (newInstance/valueOf/the field fills)
happens in the readers AFTER `resolveTrusted` returns.

The allowance set gains the TYPE-BASED branch: `isJdkContainer(cl)` — the class is
assignable to `Collection`/`Map` AND loads from the JDK (the bootstrap/platform
loader, not the application loader). By TYPE, not by the name list — finding 4's
`Collections$SingletonList` passes in BOTH formats; the 12-name SIMPLE_SPELLINGS list
stays only for the scalar spellings (String, the boxes, the primitives). The canary
threat dies structurally: an undeclared class as a container/enum/component token is
neither a JDK container nor declared → refused BEFORE any construction.

### FIX 2: the anchor hardening — the folder names are CLAIMS, not trust

The folder-supplied names (the `data/<Class>/` dir names, the structure stems — all
SIMPLE spellings) become a CLAIM tier. A claim activates for a spelling only when the
RESOLVED class is APP-KNOWN: the engine introspected it (`classesInfo` contains the
exact Class) or a closure walked it (`EMBEDDED_TYPES_WALKED`) — the JVM-side evidence
the folder cannot forge. The exact-FQCN entries (the closures, the explicit
registration) stay the STRONG tier: the app's own voice, no corroboration needed.

THE ORDERING IS PROVEN, NOT HOPED: the application class introspects BEFORE its
records parse (the resource construction fetches the metadata first — the
`createResource(resourceId, clInfo)` order, proven in the AGELIFE-57 round), and the
closure-walked classes carry the marker. The multi-root strict reads keep working:
each root the application loads names and introspects itself before its base parses.
The forged empty `data/StringBuilder/` whitelists nothing: StringBuilder is never
introspected or walked in a JVM that did not use it. The documented v1
same-simple-name over-allowance remains (a claim + a DIFFERENT application's
introspected class with the same simple name) — the collision is the documented
limitation, not a new one.

### FIX 3: the subtype registration surface

`XdStorageConfig.Builder.trustedClasses(Class<?>...)` (+ the Collection overload) —
the FQCNs of the types the application vouches for explicitly (the runtime subtypes of
an Object/interface/abstract-declared field: their names live in no closure by
construction). The config feeds `addTrustedClasses` at the storage open (the exact-FQCN
STRONG tier). The static `addTrustedClasses` API stays (the programmatic path).

### THE PINS (red-before on the current main, the bypass/forge/refusal alive)

1. THE CANARY: a collection block's class token naming the counting-canary class
   (`app.trustcanary.` — outside the engine-owned prefix) → the load refuses AND the
   canary's constructor count == 0 (red: the constructor runs 50+ times, the read
   answers OK — the friend's verified shape).
2. THE FORGED DIR: the empty `data/StringBuilder/` + a record token
   `java.lang.StringBuilder` → refused (red: the suffix match whitelists, the record
   loads).
3. THE SUBTYPE: the config-registered subtype reads; the unregistered one refuses.
4. THE CONSISTENCY: `Collections$SingletonList` reads in YAML AND XML (red: the XML
   half refuses).


## THE IMPLEMENTATION LANDED (2026-12-04 — feature/2.2.0-trustbdy2)

**FIX 1+4:** all five `XdStorageYamlBlockContainersReader` resolution sites (the enum,
the collection class, the array component, the typed node, the typed item) route
through `resolveTrusted`. `resolveTrusted` restructured to RESOLVE FIRST, GATE SECOND —
the resolve is a name→Class LOAD only (`forName(initialize=false)`: no statics, no
instantiation; the registry-first identity order preserved) — and gains `isJdkContainer`
(the JDK `Collection`/`Map` by TYPE — finding 4's format consistency). An unknown name
resolves to nothing: the gate still decides by NAME (an unclaimed unknown = the trust
refusal, not a bare `ClassNotFoundException` — the red-before of the injected-pin run).

**FIX 2:** the folder-supplied names = the CLAIM tier; a claim corroborates only
against `EMBEDDED_TYPES_WALKED` — the closure marker the post-gate walks set for the
application classes they walked. THE METADATA INTROSPECTION (`classesInfo`) IS
DELIBERATELY NOT EVIDENCE: a foreign-allowance read introspects the foreign class into
the registry — the combined-run regression proved a claim + that introspection defeats
the gate (the forged claim + the opt-out test's read → the gate passed and the fill
answered the null-key NPE). The JDK classes never enter the marker (both walks gate on
`isApplicationClass`) — a forged claim for a JDK name can NEVER corroborate.

**FIX 3:** `XdStorageConfig.Builder.trustedClasses(Class<?>...)` (+ the Collection
overload) → the exact-FQCN STRONG tier at every open (`ServicesLocator` feeds
`addTrustedClasses`). The static `addTrustedClasses` stays (the programmatic path).

**THE DEFENSE IN DEPTH (found by the combined-run regression):** the data resource's
prepare refuses a parsed record whose class ≠ the resource's entity class LOUDLY (the
TrustBoundary naming) — the alien record used to poison the cache with a null key (the
NPE at `fillCache`). The foreign-classes allowance waives the guard (the documented
opt-out semantics — the alien read proceeds on its own merits; the opt-out pin stays
green).

**THE TWO-WALK COEXISTENCE (the deliberate non-marking):** the named-closure walk
(AGELIFE-57, `getClassInfo`-hooked) does NOT set `EMBEDDED_TYPES_WALKED` — that marker
means «the COMPLETE embedded closure (the value objects AND the enums) is trusted» and
only the post-gate embedded-types walk (PR 135) owns it; this walk skips the enums by
design and its names join the EXACT tier, which needs no marker. Marking here would
short-circuit the complete walk — the pr-135 probe scenario (the enum behind the
generics) refused. Found by the pin run, fixed, pinned.

**THE PINS** (`XdStorageTrustBoundaryContainerGatePinTest` ×4, red-before on the
pre-fix main): the canary (the undeclared container token: the load refuses, the
constructor never runs — the counting canary in `app.trustcanary`), the forged dir
(the empty `data/StringBuilder/` whitelists nothing), the subtype (the registered
reads, the injected never-introspected token refuses — the never-registered TWIN
cannot prove this in-JVM: the write session introspected it, the resolver path knows
the class; the gate fires for the names no JVM-side evidence knows — the friend's
fresh-JVM shape), the consistency (`SingletonList` in YAML and XML).
