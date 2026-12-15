---
title: "[2.3.0][MVCC-F2][P0-candidate] В SNAPSHOT (изоляция по умолчанию) теряются подтверждённые обновления: 313–318 из 320"
labels: [2.3.0-train, engine, mvcc, p0-candidate, reported]
status: done (REFUTED ON MAIN (2026-12-15, the night session: the fresh SNAPSHOT reader after the 320 committed updates = …)
---

> done — REFUTED ON MAIN (2026-12-15, the night session: the fresh SNAPSHOT reader after the 320
> committed updates = 320/320, the pin XdStorageMvccF2FreshReaderSeesAllTest). REOPENABLE with the
> reporter's exact repro. Filed 2026-12-15 ~02:49 from the architect session's nightly MVCC sweep —
> THE CLAIMS AS REPORTED; the independent reproduction = the FIRST acceptance item)


## Summary

REPORTED (verbatim): в SNAPSHOT — уровне изоляции ПО УМОЛЧАНИЮ — теряются
подтверждённые (committed) обновления: наблюдается 313–318 из 320 (the reader's
snapshot misses the commits that happened BEFORE the reader's begin — the
committed-data-visibility violation, the strongest claim of the four).

THE TRIAGE QUESTION: a SNAPSHOT reader that began AFTER a commit must see that commit.
The claim «теряются подтверждённые обновления» = the fundamental visibility bug (the
cache's READ COMMITTED posture? the infra visibility budget «serving absent»? the
known failure family «stayed invisible past the wait budget»?). The deterministic
range (313–318, not a constant) smells like the timing/wait-budget shape.

## Acceptance

- [ ] The independent deterministic reproduction (the 320 committed updates → the
      fresh SNAPSHOT reader → count) — or the refutation.
- [ ] The triage: the visibility defect vs the known wait-budget family vs the test's
      own transaction discipline (the reader's begin timing).
- [ ] The fix or the honest reclassification (the documented posture reference).

Estimate: triage 0.5; the fix = the found-cause-dependent.

## References

- the architect session's nightly MVCC sweep (the WhatsApp message 2026-12-15 02:49);
- the failure families: «stayed invisible past the wait budget — serving absent»
  (.agents/skills/dbms-developer references/failure-families.md);
- docs/analysis/TX_COMMIT_ROLLBACK_MODEL.md.
