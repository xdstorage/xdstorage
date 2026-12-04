---
title: "[2.2.0][TRUSTBDY2] The trust-gate follow-ups from PR 135: the YAML containers bypass the gate (security), the forgeable declared-set anchor, the runtime-subtype registration, the XML vocabulary"
labels: [2.2.0-train, P1, engine, security]
status: open (2026-12-03: filed from the PR 135 review — the friend's four verified findings «left for your word»; MERGE PR 135 FIRST — its fix is real, reproduced on main and verified on the branch)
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

- [ ] PR 135 merged (the prerequisite).
- [ ] The canary pin green (no undeclared class instantiates through the containers).
- [ ] The forgeable-anchor pin green (the empty forged dir does not whitelist).
- [ ] The subtype registration surface landed + pinned; the XML/YAML consistency pinned.
- [ ] The full suite ×3 + doc-contract green.

Estimate: ~2–3 sessions (the security design round + the implementation).

## References

- PR 135 (4 commits: 5010418/f9f8506/60fc4c5/3fec819; the fork CI green; the review
  probe 2026-12-03: red on main, green on the branch), task 37 (the gate's origin),
  task 58 (the guide consuming the trust model).
