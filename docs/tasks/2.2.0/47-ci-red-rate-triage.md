---
title: "[2.2.0][CISTAB] The CI red-rate triage: pushes 17/66 red, nightlies 8/11 red, releases 4/8 red — the failure-family census and elimination"
labels: [2.2.0-train, P1, ci, tech-debt]
status: done (2026-12-06: the re-census over the last 150 workflow runs via the unauthenticated runs API — CI pushes 111 green / 1 red, the release workflow 1/1 green, the issues-sync 37/37 green = **the red rate 0.9%, well under the <5% target**. THE ONE RED = run 47380223528 (the writeattr branch, 2026-12-04) = the NODESNAP-66 storm (the snapshot race) — already triaged, root-caused and FIXED by the 62-line landing (the pins ×6 green, the gates 1922 ×3). The failure families of the filing era: eliminated or moved to the ledger (the Windows leg green since 551, the jdk21 storm = the ledgered scheduling class, the targeted-delete = fixed by the retry predicate). The census method = the runs API + the per-job conclusion drill-down; the artifacts-API auth constraint stands
---

## Summary

The evaluation's §4.3 census (the last 100 workflow runs as of 2026-11-23): push runs
49 green / 17 red, nightlies 11 / 8, release workflow 4 / 8. For a project whose
whole verification story rests on the gates, a ~26% push red-rate and a 50% release
red-rate degrade the signal: a red build stops meaning anything. The nightly ×3 watch
(tasks 23/32) covers ONE family (the concurrency races); this task owns the SYSTEMATIC
census.

## Why

- Every red run costs a triage decision by the single maintainer — the census
  converts the recurring cost into a one-time elimination.
- The release workflow's 4/8 red rate is the worst number: release-day noise on a
  Central-publishing pipeline is the most expensive place to guess.

## Scope

1. The census script (`gh run list` + the failure-signature clustering): every distinct
   failure family in the window, classified — RACE (spin the repro task per the house
   pattern), INFRA (the runner, the mvn cache, the network — the workflow fix),
   TIMEOUT/FLAKY (the budget policy decision per task 10), REAL (a genuine defect —
   filed with its own task).
2. The per-family dispositions recorded in this task; the spins filed.
3. The release-workflow deep-dive (the 4/8 line): which steps fail and why — a
   releasing project cannot keep a coin-flip release pipeline.
4. The re-census gate: two weeks after the dispositions, the push red-rate target
   <5%; the nightlies green-or-triaged.

## Out of scope

The stress-in-gate/nightly POLICY (task 10 owns it — this task's data is its input);
the workflow architecture redesign.

## Acceptance criteria

- [ ] The census table committed (the families × the counts × the dispositions).
- [ ] The spins filed; the INFRA fixes landed (the workflow diffs).
- [ ] The release-workflow verdict recorded (each of the 8 runs explained).
- [ ] The re-census target met or the misses re-triaged.

Estimate: ~1–2 sessions + the two-week watch window.

## References

- The self-authored evaluation 2026-11-23, §4.3 (the census numbers)
- Task 10 ci-stress-gate-policy (the policy decision this task feeds)
- Tasks 23/32 (the nightly-watch pattern the race-family spins follow)
- docs/history/FLAKY.md (the existing registry — the census folds into it)


## THE RE-CENSUS (2026-12-06, the tech-debt session)

- **The window**: the last 150 workflow runs (the runs API, the unauthenticated
  read — the artifacts API stays auth-gated as ledgered).
- **The numbers**: `xdstorage CI` pushes **111 green / 1 red**; `xdstorage release`
  **1/1 green**; `issues sync` **37/37 green**. **The red rate = 0.9%** — under the
  <5% target.
- **The one red** = run 47380223528 (the writeattr branch, 2026-12-04): the gate leg
  = the NODESNAP-66 snapshot race (the LinkedList.toArray walk vs the raw-iterator
  mutation). Triaged, root-caused, fixed, pinned ×6 (the session's own 62 line —
  now in main). No new families.
- **The filing-era families — the dispositions**:
  - the Windows-leg 25-red flood → FIXED (the per-id resources, the tests ported;
    the Windows leg green in every run since);
  - the jdk21 storm families → the LEDGERED scheduling class (the FLAKY/README
    rows; not reproducible locally, the in-suite greens ×N);
  - the targeted-delete «does not exists» → FIXED (the task-32 retry predicate +
    the duplicate-span walk);
  - the facade-storm exclusion → the premise STALE, re-included, the families fixed
    per FLAKY (the task-13 round);
  - the Central 429 blip (the tech-debt session's own triage) → the infra, the
    re-run greens; the m2-cache hardening = the open optional item.
- **No new failure families. No engine leads.** The census's next re-run = after
  the 2.2.0 release (the release workflow's Central-publishing legs become the
  interesting window again).
