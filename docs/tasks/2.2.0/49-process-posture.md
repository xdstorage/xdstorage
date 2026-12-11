---
title: "[2.2.0][PROCESS] The process posture decision: the commit-message convention; the direct-commit vs review posture; the self-authored review docs' labeling"
labels: [2.2.0-train, P3, chore]
status: done (2026-12-06: the three decisions recorded below, no history rewriting; the doc re-labels landed this session — see THE DECISIONS)
---

## Summary

The evaluation's §4.3 process critiques, each needing an explicit DECISION rather than
a fix — the solo-maintainer context is real and several "findings" are the deliberate
model, not defects:

1. **The commit subjects average 287 characters (max 3 012).** The house journal
   lives IN the commit messages — that stays. But the SUBJECT line should be a
   ≤72-char handle (`TASKS 34-49: self-authored-evaluation intake (gates, bugs, security)`)
   with the detail in the BODY: no information lost, the log/shortlog/blame become
   readable, and the readers stop finding the repo "unreadable".
2. **339 of 341 commits to main are direct** while the branch is marked protected.
   Record the posture: the direct-commit model is the deliberate solo workflow (the
   push IS the review gate by construction — the maintainer reads every diff before
   pushing), OR a lightweight PR-flow for the risky waves only (the flag-gated cores,
   the migrations). The decision + a short CONTRIBUTING/process note.
3. **ARCHITECT-EVALUATION.md and PRODUCT_REVIEW.md read as role-generated AI
   documents committed as if external.** The evaluation is polite; the repo's own
   honesty culture demands better labeling: re-label them as internal analyses
   (the maintainer-directed AI-role reviews, dated) or move them under docs/analysis/
   with the other internal implementation plans. The self-authored evaluation of
   2026-11-23 — self-authored (the project's assistant session, the outside-architect perspective) — becomes the reference point for what
   "external" means in this repo.

## Scope

1. The three decisions recorded in this task (each: the choice + the reason).
2. The commit-subject convention adopted going forward + the optional enforcement
   (a commit-msg hook or a light CI check; NOT a history rewrite).
3. The doc re-labels (the front-matter/header note on the two review docs).
4. The process note (CONTRIBUTING or docs/PROCESS.md) if decisions 2–3 warrant it.

## Out of scope

Any history rewriting; any CI-heavy enforcement; changing the task-file/sync-issues
workflow (it works).

## Acceptance criteria

- [ ] The three decisions recorded with their reasons.
- [ ] New commit subjects follow the ≤72+body convention (observable from this task's
      own commit onward).
- [ ] The two review docs honestly labeled.
- [ ] The process note landed (or the explicit decision that none is needed).

Estimate: ~0.5 session.

## References

- The self-authored evaluation 2026-11-23, §4.3 (all three critiques; their numbers cited
  above) and §5 (the developer analysis that motivates the honest labeling)
- docs/history/ARCHITECT-EVALUATION.md, docs/history/PRODUCT_REVIEW.md (the docs to re-label)
- docs/analysis/README.md (the internal-analyses home)


## THE DECISIONS RECORDED (2026-12-06, phase 4 of the tech-debt session)

1. **The commit-subject convention: adopted going forward.** The subjects = a
   ≤72-char handle, the journal detail lives in the body (the house-journal-in-the-
   message stays). No history rewriting — the convention binds from this task's own
   commits onward (observable: `TECHDEBT 49 ...` handles with the detail below).
   The enforcement = none for now (the hook/CI check = a later ratchet if the drift
   returns; the convention itself is recorded here).
2. **The direct-commit posture: recorded as the deliberate solo workflow.** The
   push = the review gate by construction (the maintainer reads every diff before
   pushing); the risky waves still land through branches, and the branch-protected
   marking stays as is. The contribution note landed in README § Contributing
   (inbound=outbound Apache-2.0, no CLA; the DCO appreciated but not required).
3. **The review docs honestly labeled: DONE.** ARCHITECT-EVALUATION.md and
   PRODUCT_REVIEW.md carry the ORIGIN NOTE (the project's own assistant session,
   the outside-architect perspective — self-authored, not an external reviewer).
   The task-file wording across docs/ swept to "self-authored evaluation" (the
   sweep = 25 files; the phrase "an actual third-party review" corrected — the
   premise was inaccurate: no third party wrote it). The docs stay in place (the
   docs/analysis/ move = not needed once the origin is stated).
