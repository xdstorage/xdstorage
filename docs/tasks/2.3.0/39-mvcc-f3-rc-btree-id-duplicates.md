---
title: "[2.3.0][MVCC-F3][P0-candidate] В READ_COMMITTED с B+tree-индексом id записи создаются дубли [sic: «создаются деньги» в источнике] — заявленная причина: одна неиспользуемая строка resource.read(…)"
labels: [2.3.0-train, engine, mvcc, p0-candidate, reported]
status: done (REFUTED ON MAIN (2026-12-15, the night session): the independent best-effort reproduction FAILED to …)
---

> done — REFUTED ON MAIN (2026-12-15, the night session): the independent best-effort reproduction
> FAILED to materialize the duplicates — the concurrent RC saves (10 writers × 20) on a B+tree
> id-index class yield ALL-UNIQUE ids and the exact count (the pin XdStorageMvccF3RcBtreeIdsTest,
> green). The report's «unused resource.read» pointer = against ITS OWN divergent clone state
> (qwen/xdstore, the older revision + its uncommitted drafts) — not found on main. REOPENABLE if the
> reporter supplies the exact failing scenario/sequence on a tree matching main. Filed 2026-12-15
> ~02:49 from the architect session's nightly MVCC sweep.


THE CI CATCH (2026-12-15, the run 133718942804, the ubuntu-26.04 2-core runner): the
pin's FIRST version failed on CI — ONE write of 200 refused with the commit-time
conflict — THE FIRST-COMMITTER-WINS WORKING AS DESIGNED under the true 2-core
parallelism (my box's faster cores hid the timing). THE TEST REDESIGNED to the
contract semantics: the retry loop (the fresh tx ×5) absorbs the designed conflicts,
the hard failures captured WITH the messages (the first version swallowed the cause —
the logging lesson), then the unique-ids assertion runs. ×5 local green. THE F3
duplicate claim = STILL REFUTED: even the CI-conflicted run landed every write through
the retries with the unique ids.

THE CI ROUND 2 (2026-12-15 ~06:11, the run on the MERGED main @5de5216a): the hardened
classification STILL missed the precise message — «object of class XdStorageBTree with
id RcDoc-id_index CAN NOT BE UPDATED by transaction …»: the commit-time
first-committer-wins on the TREE-OBJECT RECORD ITSELF (the tree header = the natural
serialization point — all 10 concurrent writers mutate it, the losers refuse BY
DESIGN; the spelling = «can not» with the space, vs my «cannot be locked» pattern →
the hard-failure at attempt 1 without any retry). THE FIX (358bcd58): the revalidation
family («can not be updated by transaction» / «can not be locked by transaction») =
retryable with the backoff; ×3 local green. THE F3 duplicate claim = STILL REFUTED
(the losing writes retry and land with the unique ids — the CI failure = MY TEST's
classification, not the engine).

## Summary

REPORTED (verbatim): в READ_COMMITTED с B+tree-индексом id записи создаются деньги
[sic — вероятно «дубли»]. Заявленная причина — одна неиспользуемая строка
`resource.read(…)`: the claimed root = a single dead/unread call whose removal (or
correct placement) fixes the duplicate-id visibility under READ_COMMITTED on the
B+tree id-index classes.

THE TRIAGE QUESTION: the B+tree id-index path = the A2.3 mixed-key + the overlay
territory; a duplicate-id VISIBILITY under RC = either the overlay-apply ordering or
the read-path double-count. «Одна неиспользуемая строка» = the precise pointer — the
verification starts there.

## Acceptance

- [ ] The independent deterministic reproduction (the RC + the B+tree id-index
      sequence that yields the duplicates) — or the refutation.
- [ ] The named `resource.read(…)` line verified as the cause (the pointer checked).
- [ ] The fix with the red-before pin (the duplicates impossible) + the estate ×3.

Estimate: triage+fix 0.5–1 (the pointer is precise if it holds).

## References

- the architect session's nightly MVCC sweep (the WhatsApp message 2026-12-15 02:49);
- docs/analysis/BTREE_MUTATION_OVERLAY.md; the A2.3 mixed-key record (MASTER-PLAN).
