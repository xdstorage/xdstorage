---
title: "[2.3.0][IDXCONC] The concurrent index reads — the narrow MULTIREAD remnants: the fold-window read races and the mount's maintenance policy (defer vs refuse), the last XPROC read-side remnant"
labels: [2.3.0-train, engine, reliability]
status: done (BOTH LEGS LANDED: the defer-scan leg 2026-12-14 (the mount serves the torn/misordered tree by the honest scan, the zero rebuild writes, the pins XdStorageDeferredScanMountTest); the fold-window leg 2026-12-18 (feature/readcommit-51): THE ANALYSIS = the fold writes = the atomic rename (the data/index bases = physically safe), THE WINDOW = the search-index journal replace mid-read (the mount's transient IOException = the loud false «cannot be replayed» — the 48-IDXJREPLAY shape) → THE MITIGATION = the mount-mode retry 3×100ms (replaySearchIndexJournal wrapper) + THE JOURNAL-STATE MATRIX PINS (XdStorageFoldWindowRetryPinTest: the missing/restored/torn-tail/corrupt cells — the mount survives all four, the tolerant reader never dies on the content, the loud = only the IO failures). The estate 2290/0/0. Filed 2026-12-11
---

> open (filed 2026-12-11 from the MULTIREAD 28 second pass — the version-mix misdiagnosis corrected;
> the deep concurrent work lands IN THE 2.3.0 train — the time to January is enough, per the owner.
> THE DEFER-SCAN LEG LANDED 2026-12-14: the mount serves the torn/misordered tree by the honest
> deferred scan, ZERO rebuild writes beside the writer — the pins XdStorageDeferredScanMountTest
> (the red proved the mount physically rebuilt: the header replaced); the EMBEDDING Lifecycle
> paragraph updated. THE FOLD-WINDOW ATOMICITY LEG STAYS OPEN — the writer-side fold is still not
> atomic (32 closed the recovery routing, not the write pattern).)


## Summary

MULTIREAD (28) delivered the read-only mount: the second process reads a live base
beside the writer. Two narrow remnants stay, now precisely diagnosed:

1. **The fold-window read race.** The writer's journal fold rewrites the fragment
   files; a mount's lazy prepare reading a fragment MID-FOLD observes the torn state.
   The window = narrow (the fold = the fast atomic-ish rewrite), the probability =
   low, but the contract deserves either the proof of safety (the atomic rename? the
   fold's write pattern analysis) or the mitigation (the retry-on-torn-read in the
   mount mode).
2. **The mount's maintenance policy.** When the mounted search detects the index
   maintenance need (the misordered enum tree, the torn pair), the heal-write refuses
   (the mount never writes). The current = the error with the honest message. The
   policy decision: keep the refuse (the writer heals first — the documented flow) OR
   the defer-skip (the search answers possibly-stale with the warning, the maintenance
   deferred to the writer). The refuse = the current default, kept until the owner
   says.

## Acceptance

- [x] The fold's write pattern analyzed and documented (the atomicity proof: the
      writes = XdStorageAtomicFile.writeReplacing = the atomic rename — the
      fragments/bases = physically safe); THE WINDOW = the search-index journal
      replace mid-read → the mitigation landed (the mount-mode retry 3×100 ms
      + the journal-state matrix pins A–D).
- [x] The mount's maintenance policy = the decision recorded (the refuse stays or the
      defer lands) with the pins. — THE DEFER LANDED (2026-12-14, the owner's
      «делай по defer-scan» from 2026-12-13): the mount answers the torn/misordered
      index tree by the honest class scan (the A-5 recipe), the deferred plan named in
      the log, the heal belongs to the writer at its next open; the scan carries the
      primary-equality queries (the rest refuses loudly naming the deferred plan);
      the broken DATA still refuses (the scan hits it). The pins:
      XdStorageDeferredScanMountTest (the mount + the torn tree → the scan answer +
      the byte-exact no-write proof; the mount + the torn tree + the broken data →
      the loud refuse; the red run proved the pre-implementation mount physically
      rebuilt the tree — the header was replaced beside the writer, the bug the
      defer-scan removes). The writer's heal path unchanged (the byte-exact
      XdStorageTornTreeRecoveryTest stays green).
- [x] The EMBEDDING § Lifecycle mount paragraph updated with the final wording.

Estimate: ~1 session.

## References

- docs/tasks/2.3.0/28-multiread.md — the mount (the second pass corrected the
  misdiagnosis: the version mix, not the races, was the first demo's cause);
- docs/tasks/2.2.0/20-cross-process-coordination.md — the resolved XPROC round (the
  read-side delivered; this task = the last remnant);
- docs/AGENT-ACCESS-GUIDE.md § The seat and the mount — the user-facing wording to
  finalize.
