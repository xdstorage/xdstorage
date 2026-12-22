---
title: "[2.3.0][MVCC-F1][P0-candidate] SNAPSHOT-читатель видит состояние, которого никогда не было (x=990 y=1000 z=1000, сумма 2990 вместо 3000) — заявленная причина: запись хранит только одну предыдущую версию"
labels: [2.3.0-train, engine, mvcc, p0-candidate, reported]
status: reopened (2026-12-22) — the REFUTED verdict was wrong: the pin reproduces on main (F1: x=990 y=1000 z=1000, 3/3 with the disabled deactivated; F4: 300 of 7 306 reads saw a listed child missing). Moved to the 2.4.0 train as the head priority — the multi-version read view design round first
---

> done — REFUTED ON MAIN (2026-12-15, the night session: the held snapshot survived the DOUBLE
> update consistently, the pin XdStorageMvccF1SnapshotConsistencyTest; the fresh = the C3).
> REOPENABLE with the reporter's exact repro. Filed 2026-12-15 ~02:49 from the architect session's
> nightly MVCC sweep — THE CLAIMS AS REPORTED (the WhatsApp message); the independent reproduction =
> the FIRST acceptance item; the triage question = the defect vs the documented single-prev-version
> boundary)


## Summary

REPORTED (verbatim, the architect session): SNAPSHOT-читатель видит состояние,
которого никогда не было: `x=990 y=1000 z=1000`, сумма 2990 вместо 3000. Заявленная
причина: запись хранит только одну предыдущую версию (single prev-version per record).

THE TRIAGE QUESTION (the honest framing): the single prev-version chain = the KNOWN
engine design (the prevObject restore; the multi-version depth = 1). Two interleaved
updates of the SAME record while a reader holds the old snapshot = the reader's version
is gone — the reader observes a never-committed combination. Is this (a) a real defect
against the documented SNAPSHOT semantics (GUIDE § Transactions: «readers see a
consistent snapshot, never a half-committed one» — a never-existed state violates
EXACTLY this sentence), or (b) the undocumented depth-1 boundary that the docs should
state? Either way the docs lie today: the guarantee sentence and the depth disagree.

## Acceptance

- [ ] The independent deterministic reproduction (the three writers × the reader's
      long snapshot; the claimed figures x=990/y=1000/z=1000) — or the refutation.
- [ ] The triage verdict recorded: the defect vs the depth-1 boundary.
- [ ] The fix (the deeper version chain or the reader-pinning) OR the boundary
      documented in GUIDE/EMBEDDING with the loud wording; the never-existed state
      must either be impossible or named.

Estimate: triage 0.5; the fix = the design round (the version-chain depth = the
structural change — cf. the frozen F-1 «Phase 3b structural MVCC» in MASTER-PLAN).

## References

- the architect session's nightly MVCC sweep (the WhatsApp message 2026-12-15 02:49,
  the screenshot in the owner's Downloads);
- GUIDE.md § Transactions (the SNAPSHOT sentence), docs/analysis/TX_COMMIT_ROLLBACK_MODEL.md;
- MASTER-PLAN § F-1 (the frozen structural MVCC — the thaw condition matches).
