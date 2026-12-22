---
title: "[2.3.0][MVCC-F4][P0-candidate] В SNAPSHOT родитель ещё перечисляет ребёнка, которого чужой коммит уже удалил, и тот не загружается"
labels: [2.3.0-train, engine, mvcc, p0-candidate, reported, foreign-keys]
status: reopened (2026-12-22) — the REFUTED verdict was wrong: the pin reproduces on main (F1: x=990 y=1000 z=1000, 3/3 with the disabled deactivated; F4: 300 of 7 306 reads saw a listed child missing). Moved to the 2.4.0 train as the head priority — the multi-version read view design round first
---

> done — REFUTED ON MAIN (2026-12-15, the night session): the exact reported scenario (the
> held-SNAPSHOT reader + the concurrent legal FK delete-cycle) lands INSIDE THE DOCUMENTED CONTRACT
> — the parent stays functional, the child resolution = either the quiet collection-skip or the
> TYPED ReferenceInvisibleException family, never raw (the pin
> XdStorageMvccF4SnapshotStaleChildTest, green). The reported «не загружается» = the designed typed
> contract misread as a bug, or the divergent clone's behavior. REOPENABLE with the reporter's exact
> sequence that shows a RAW failure. Filed 2026-12-15 ~02:49 from the architect session's nightly
> MVCC sweep.


## Summary

REPORTED (verbatim): в SNAPSHOT родитель ещё перечисляет ребёнка, которого чужой
коммит уже удалил, и тот не загружается — the stale-parent-lists-deleted-child shape:
a SNAPSHOT reader's parent graph carries the child id that a concurrent commit
removed; the child load fails (dangling reference inside a snapshot).

THE TRIAGE QUESTION: the documented posture says the reference loads throw
XdStorageReferenceInvisibleException for the MVCC-invisible targets and the collection
form skips them quietly (GUIDE § load) — the reader SHOULD get the invisible-skip, not
a hard failure. The claim «не загружается» = either the missing invisible-skip on the
parent-graph path or the FK-tree snapshot gap. The FK trees under the reader = the
staged-overlay read — the deleted-child entry surviving in the reader's tree view.

## Acceptance

- [ ] The independent deterministic reproduction (the parent with the child; the
      concurrent delete-commit; the SNAPSHOT parent read → the child load) — or the
      refutation.
- [ ] The triage: the invisible-skip contract violated vs the FK-tree snapshot gap.
- [ ] The fix (the skip per the documented load contract, or the tree-view snapshot)
      with the red-before pin.

Estimate: triage 0.5; the fix = the found-cause-dependent.

## References

- the architect session's nightly MVCC sweep (the WhatsApp message 2026-12-15 02:49);
- GUIDE.md § load (the ReferenceInvisible contract), docs/analysis/FOREIGN_KEYS.md;
- docs/analysis/TX_COMMIT_ROLLBACK_MODEL.md.
