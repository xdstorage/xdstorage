# MODEL-QUESTIONS — the open design questions of the universe model

The model round of 2026-12/08: the user's sketch (Universe → Cluster → Galaxy →
StarSystem → stars) completed with the rogues, the asteroids, the comets, the belts
and the metrics. Everything below is a QUESTION, not a decision — we review them
together when the model round is declared done. The verified constraints the
questions lean on: ONE search index per class (non-repeatable, no container), the
enum ranges refused loudly (2.2.0/73), the undeclared index names answer silently
empty (2.3.0/10 F-B), the parent object filled by the application, never by the
engine.

## The indexes added without questions (the obvious ones)

`by_universe_name`, `by_cluster_name`, `by_galaxy_name`, `by_system_name`,
`by_star_name` (existed), `by_planet_name` (existed), `by_moon_name` (existed),
`by_belt_name`, `by_asteroid_name`, `by_comet_name` — the point lookups by name,
one per class, the name as the primary index value.

## Q1 — the second index on Planet: the distance range

The `range FROM TO` walkthrough filters client-side over a full scan. The real
answer wants `by_planet_distance` (a BTree range walk over `distanceAu`), but the
one-index-per-class limit forces the choice between it and `by_planet_name` — and
the name wins (the FK navigation and every lookup path uses it). Engine ask:
either the multi-index support (a repeatable annotation / a container), or a
composite primary (name + distance in one tree). Which shape do we want in 2.3.0?

## Q2 — the enum EQUALS filters want indexes

`planets --type GAS_GIANT`, the asteroids by spectral type, the galaxies by type —
all client-side filters today. The undeclared-index query would be the F-B silent
empty, so the app filters in memory — honest but O(n). With multi-index (Q1) these
become `by_planet_type`, `by_asteroid_spectral`, `by_galaxy_type`. Same engine ask.

## Q3 — searching the rogues: is there a null criterion?

`roguePlanets()` and `interstellarComets()` scan-and-filter on `star == null`.
Does the engine want a null/missing-value criterion (`IS NULL` in the query API)?
Or is the back-reference's absence indexed at all (the FK reverse tree holds only
the bound children — the rogues are invisible to it by construction)?

## Q4 — StarSystem.planets: the two-parent child (REMOVED from the model)

The sketch held `List<Planet> planets` on StarSystem while Planet already has
`@XdStorageParentObject SolarStar star`. That would give Planet TWO FK relations.
Questions for the engine: is a two-parent child legal/coherent at all (the vetoes,
the cascade from both sides, the reverse tree of which relation answers the load)?
The model now keeps ONE parent per planet (a system's planets = the union over its
stars); revisit only if the engine answer is a clean "yes".

## Q5 — childrenIndexes: worth wiring for Belt→Asteroid?

The engine supports searching children THROUGH the parent's index
(`childrenIndexes` + `XdStorageChildCriterion`, the Ship→crew precedent). The belt
navigation works fine through the stored collection (the moons-of pattern), so the
child-index wiring is extra machinery for a query we have not needed yet. Wire it
now for the practice, or wait for a real "find the asteroid by name inside THIS
belt" query?

## Q6 — the embedded list round-trip: Galaxy.blackHoles

BlackHole is `StoreWithParentObject` (embedded) and rides a plain (non-AutoSave)
`List<BlackHole>` field on Galaxy — the embedded children serialize into the
galaxy's own file (the Ship→crew precedent). Verified in the round-trip pin; if it
ever misbehaves, the suspect = the embedded-collection serialization, not the FK.

## Q7 — Planet.discoveryYear changed String → Integer

Safe for the current base (every stored value was null — the planets were created
before the field had values). The general lesson stands: a type change on a
POPULATED field is a structure-update round (`executeStructureUpdate` / the
schema-diff tools), not a silent swap.

## Q9 — the lazy getter's tx-free access crashes with an internal NPE (the engine finding)

CAUGHT BY THE ROUND'S PIN LIVE: `roguePlanets()` called the lazy `getStar()`
(`@XdStorageLoadByGetMethod` on Planet.star) after its read transaction had committed —
the generated wrapper (`Planet_…SimpleWrapper.getStar`) entered the lazy path, found no
thread-bound transaction, tried to mark the (null) transaction rollback-only and died with
a raw `NullPointerException: Cannot invoke "…markRollbackOnly…" because "<local1>" is null`.
Two layers: the application must filter in-tx (fixed in the service), but the ENGINE owes a
loud refusal here — «the lazy access requires a bound transaction», not an internal NPE
(the E6 loudness family, scaled to the generated code). Also unknown: whether the
in-tx lazy getter on a NULL reference (the rogue's star = null) returns null cleanly or
crashes the same way — the round's test now exercises exactly that path; if red, the
wrapper needs the null-reference short-circuit too. Candidate: the 2.3.0/10 family (the
LoadByGetMethod findings) or its own task.

## Q8 — the CLI surface for the universe chain

The service has addUniverse/addCluster/addGalaxy/addStarSystem/addStarToSystem +
universeByName (the tests exercise the chain end-to-end), but the CLI grew only the
solar-scale commands (add-rogue/add-belt/add-asteroid/add-comet/belts/asteroids-of/
comets/rogues). Do we want `add-universe/add-cluster/add-galaxy/add-system` and a
`universe` tree-print command for the play-by-hand flow, or is the chain a
test-only structure until a real use asks for it?

## Q10 — the unique names (raised by the Milky Way population plan)

THE PLAN (2026-12/08): load the largest objects of every category across the Milky Way
galaxy — the curated famous names ("Ceres", "Halley", "Sirius"...). The name indexes are
NON-unique: a duplicate insert would silently coexist (two Ceres records, both findable
by by_asteroid_name). The app-level guard (a by-name lookup before every insert, the
established "decide before the first write" pattern) is sufficient at this scale — but
the engine question stands: does the model want a UNIQUE constraint on an index (a
declared flag → the commit-time veto, the FK-veto family), or is the app-side check the
intended contract forever? Cross-class name collisions do not collide (the indexes are
per-class).

## The Milky Way population plan — the scale and the revisits (2026-12/08)

The plan: the largest objects of ALL categories across the Milky Way (the user's word).
The volume estimate: ~30–60 star systems, ~60–100 stars, ~50–100 planets, ~30–50 moons,
~15–20 asteroids, ~10 comets, 2–3 belts, 1 black hole — a few hundred records per class
AT MOST. Consequences:

- the id-index matrix STANDS (both tree types are trivial at this scale; the Asteroid
  BTree = the harmless headroom + the ordered walks); the «millions» framing in the
  Asteroid javadoc is softened accordingly;
- «the largest X» ranking queries = range walks over radius/mass — impossible today
  (the one-index limit, Q1/Q2); the honest sufficient path = the service-side scan+sort
  (milliseconds at hundreds of records); Q1/Q2 rise in value for the long term;
- the plan VALIDATES the model's shape: the binaries/triples ride StarSystem.stars
  (Alpha Centauri AB + Proxima, Sirius AB), the planets bind to the SPECIFIC star
  (Proxima b/c/d — not "to the system"), Sgr A* takes the Galaxy.blackHoles embedded
  slot, the exoplanet systems (TRAPPIST-1, HR 8799) need zero model changes.

## The id-index decisions (the 2026-12/08 round, no questions — the record)

The physical type of each class's ID index (`@XdStorageObjectIdIndexType`):

| Class | Id index | Why |
|---|---|---|
| Asteroid | **BTree, t=64** | THE mass class (the belts reach millions): the ~2× bulk-insert for the import phases, the id-ordered walk for the sweeps; the class is new — no Hash-built tree to rebuild in the base |
| Universe, Cluster, Galaxy, StarSystem | Hash (the default) | the String-UUID ids are RANDOM keys — poison for a BTree's page splits, meaningless in a key order; Hash is the natural home for UUID ids |
| SolarStar, Planet, Moon, AsteroidBelt, Comet | Hash (the default) | the point lookups dominate (the FK collection hydration loads these BY ID constantly); the counts modest; the best cold reads after restart |
| BlackHole | — (embedded) | no independent id index at all — it rides the galaxy's file |

The tree dimension (`t`, the fill factor): a node holds t−1…2t−1 keys and ONE NODE IS ONE
FILE on disk; the default 64 = the measured optimum of the config sweep (inserts, commit
latency, deletes, cold reads at small-to-medium N); below 8 is pathological on every axis.
At the example's scale (N ≈ tens per class) every tree fits in one or two nodes and `t`
is latency-irrelevant — the deviation from 64 needs a measured reason at the 10⁴–10⁶
scale, which only the asteroid class plausibly reaches. The SEARCH indexes (the name
B+Trees) keep the default t=64 everywhere.

**If a moon/planet catalog bulk import ever arrives**: switching Moon/Planet to BTree on a
POPULATED folder is a structure-update round (the stored id trees are Hash-built), not an
annotation flip — see Q7's type-change lesson.

## The model's shape (for the review)

```
Universe (ClassObjects, by_universe_name, age)
 └─ clusters: Cluster (SingleObject, by_cluster_name, distanceMly)
     └─ galaxies: Galaxy (SingleObject, by_galaxy_name, type, starCountEstimate, diameterKly)
         ├─ blackHoles: BlackHole (EMBEDDED in the galaxy's file; id, name, massSolarMasses)
         └─ starSystems: StarSystem (ClassObjects, by_system_name)
             └─ stars: SolarStar (ClassObjects, by_star_name, luminosity, age)
                 ├─ planets: Planet (ClassObjects, by_planet_name, ecc, hasRings)
                 │   └─ moons: Moon (ClassObjects, by_moon_name, orbitalRadiusKm, orbitalPeriodDays)
                 ├─ belts: AsteroidBelt (ClassObjects, by_belt_name, innerAu, outerAu, count)
                 │   └─ asteroids: Asteroid (ClassObjects, by_asteroid_name, radius, mass,
                 │                                 rotation, year, spectralType)
                 └─ comets: Comet (ClassObjects, by_comet_name, nucleus, peri/aph, period,
                                   year, cometClass) — INTERSTELLAR: star=null
The rogues: Planet with star=null, outside every collection (the verified solo save).
The dwarf planets: PlanetType.DWARF — the type already carried them.
Every parent back-ref (star/planet/belt) is SET BY THE APPLICATION — the engine
never fills it (the owner's contract, 2026-12/08).
```
