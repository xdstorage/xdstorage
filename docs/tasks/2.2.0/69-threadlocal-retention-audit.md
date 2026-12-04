---
title: "[2.2.0][TLAUDIT] The IOTLLEAK-class retention audit: every ThreadLocal, static-mutable field and long-lived cache through the 67 cycle test"
labels: [2.2.0-train, P2, engine, memory]
status: open (2026-12-05: filed after IOTLLEAK-67 — the defect CLASS is proven (a cache whose value strongly reaches the cache's owner = the eternal entry); the 67 grep covered the instance ThreadLocals of the IO factories only («none elsewhere in the engine») — this task generalizes to every long-lived holder)
---

## Summary

IOTLLEAK-67 proved a defect class the engine had never audited: **a cache entry whose
value strongly references the cache's owner is eternal** (the 67 mechanism: the
writer → services locator → factory → the ThreadLocal = the map key — the entry can
never go stale, retaining the whole storage graph per thread). The 67 closure grep
was narrow (the instance ThreadLocals in the two IO factories). This task runs the
generalized audit: **every ThreadLocal, every static mutable field, every long-lived
registry/cache in src/main** — each through the cycle test:

> Does the cached VALUE (or any object it holds) reach, strongly, the cache's OWNER
> (the object that makes the entry collectable)? Yes = the eternal-entry risk; No or
> bounded/evicted = SAFE.

## Why

- The class is proven and expensive (67: ~9.2 MB/cycle × the storage graph size ×
  every writing thread) — where there was one factory pair, there may be siblings
  (the wrapper registries, the codegen caches, the id providers, the journal
  buffers).
- The 2.1.0 task 46 precedent (the wrapper leak) shows the class recurs in this
  codebase's registry patterns — the audit is cheaper than the next production
  leak hunt.
- The IOTLLEAK fix changed the caching shape (the fresh codecs per call) — the
  audit also verifies no NEW retention appeared with the fresh-per-call pattern
  (the allocation churn shape: the short-lived writers referencing services are
  collectable by construction — verify, don't assume).

## Scope

1. **The inventory** (the grep + the read): every `ThreadLocal` field, every
   `static` mutable field (non-final collections, caches, registries), every
   long-lived instance cache keyed by something external (the class-level
   concurrent maps from 67 included) — in src/main only.
2. **The verdict table** in the task file: per entry — what it holds, the key→value
   direction, the cycle-test result, the eviction/cleanup path, the file:line.
   Each verdict: **SAFE** (no cycle / bounded / evicted) or **FINDING** (the
   cycle / the unbounded growth / the missing cleanup).
3. **The findings**: the 67-class (the eternal retention) — fixed SAME-SESSION:
   the red-before pins → the fix → the full suite ×3 (the IPO bar). The
   design-class findings (the structural unbounded growth needing a design) —
   filed as tasks, not patched blind.
4. **The 67 residual re-confirm**: the leak_probe ×N cycles on the current tree —
   the ~13.5 KB/cycle noise stands (the cheap baseline against regressions).
5. The EMBEDDING/AGENTS-GUIDE note if the audit changes any operator-visible
   memory behavior.

## Out of scope

The GC/heap tuning; the application-level (non-engine) caches; the off-heap and
the direct buffers; the speculative hardening of SAFE entries.

## Acceptance criteria

- [ ] The inventory table committed (every holder, the file:line, the cycle-test
      verdict, the cleanup path).
- [ ] Every FINDING either fixed same-session (the red-before pins + the suite
      ×3) or filed as its own task with the mechanism named.
- [ ] The 67 residual re-confirmed on the current tree (the probe numbers cited).
- [ ] The task status flipped with the table; the pins' names listed.

Estimate: ~0.5–1 session.

## References

- Task 67 IOTLLEAK (the proven mechanism — the cycle test; the pins' pattern:
  the identity + the structural ban, the heap-delta assertion REJECTED as a flake
  by construction).
- Task 46 in 2.1.0 (the wrapper-leak precedent — the same class in the registry
  pattern).
- The java-profiler skill (the heap workflow; the JDK 21 hprof facts).
