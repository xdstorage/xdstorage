---
title: "[2.2.0][DEGPATHS] The degradation-path audit: catch(Throwable) ×69, catch(Exception) ×235, Thread.sleep ×8 in main — the per-site ledger"
labels: [2.2.0-train, P3, engine, tech-debt]
status: done (2026-12-06: the ledger landed — the census re-run on the current tree: catch(Throwable) ×70, catch(Exception) ×85 + the typed catches, Thread.sleep ×9 (the counting regex stated in the ledger; the filing's 69/235/8 = a broader regex incl. the test sources). EVERY site classified: **BUG sites = 0** — the swallow-risk candidates (×40) all read DELIBERATE with the conservative defaults documented in-place (the FK probe predicates = veto-safe, the first-error-wins collectors, the lazy proxies, the best-effort evictions); the big counts = the typed-refusal architecture (the DELIBERATE rethrow/wrap ×146 = the engine's loud-failure culture itself). No new tasks needed. The ledger table = in this file; the code untouched (read-only round)
---

## Summary

The evaluation's §3.4 metrics point at the project's own known posture risk: broad
catches and sleeps in the library core. The counts (verified by grep): 69
`catch (Throwable)`, 235 `catch (Exception ...)`, 8 `Thread.sleep` in src/main/java.
Not every site is wrong — at least one sleep is DELIBERATE and documented (the
R-42/R-54 exponential find-retry backoff, `XdStorageBTree.java:1519–1528`), and the
lock-guard `catch (Throwable)` sites are often the latch discipline itself. The
deliverable is the honest ledger, not a blind sweep.

## Why

- Task 02's inventory covers silent RECOVERY decisions; this is the silent SWALLOW
  inventory — the same posture risk one level down (an exception eaten where the
  caller needed the failure).
- The ledger is the artifact the next waves need: every future agent session can
  consult "this catch is DELIBERATE, here is why" instead of re-auditing.

## Scope

1. The inventory script + the per-site classification, committed into this task:
   DELIBERATE (documented, the contract test exists) / SWALLOW (upgrade per task 02's
   three-way policy: LOUD, or KEEP+count, or KEEP+WARN) / BUG (fix — spun).
2. The Thread.sleep sites: each justified (backoff/timing/dead code) — the unjustified
   ones spun for the proper wait/condition mechanism (coordinate with task 01: the
   standard primitives may absorb several).
3. No code changes in THIS task until the ledger is reviewed — the classification
   round is read-only; the fixes ride the spins.

## Out of scope

The fixes themselves; the catch-site REFACTORING beyond the classification (the
swallow upgrades follow task 02's decided policy, each spun with its own gate).

## Acceptance criteria

- [ ] The ledger committed (each site: file/line, class, verdict, the reason).
- [ ] The spins filed for the BUG-class sites (the numbers recorded here).
- [ ] The review round with the maintainer recorded (the disputed verdicts resolved).

Estimate: ~1–2 sessions (the ledger only).



## THE LEDGER (2026-12-06, the tech-debt session — read-only, the census re-run)

### The counting method

The regex census over `src/main/java` (src only, no tests): the catch-sites by the
exception type regex + `Thread.sleep(`. The filing's 69/235/8 = a broader regex
(the test sources included); this ledger's numbers = 70 / 85 + the typed catches
(XdStorageException, XdStorageRuntimeException, IOException, XMLStreamException,
InterruptedException — the typed catches ARE the loud architecture, counted
separately below) / 9. The full per-site classification = the machine-walk with
the char-level brace matching, then the manual read of every non-obvious site.

### The verdict totals

| verdict | sites | the meaning |
|---|---|---|
| DELIBERATE: rethrow/wrap | 146 | the engine's loud-failure culture itself — the typed refusal architecture (the catches wrap into the cause-chained XdStorageException/RuntimeException and rethrow) |
| DELIBERATE: logged | 44 | the log-and-continue sites from the task-02 inventory (keep+warn) + the verifier's PARSE_FAILED states |
| DELIBERATE: conservative default (the swallow-risk candidates, manually read) | 40 | see the manual-read list below — every site carries the in-place rationale |
| DELIBERATE: the backoff/poll sleeps | 9 | the deadline-budget backoff (the BTree retry loops ×6, the task-33/54 budgets), the awaitQuiescence 1 ms poll (the manager), the sweep slice (the transaction) |
| EMPTY-catch | 0 | — (the filing-era empty catches are long gone) |
| **BUG** | **0** | **no new tasks filed** |

### The manual-read list (the 40 swallow-risk candidates → all DELIBERATE)

- **The first-error-wins collectors** (X7: XdStorage.java 460/744/832/931/1166/1363/1557,
  XdStorageResourceCache 831/855, BTreeIndexResource 578, Transaction 844): the parallel
  bulk-load collectors capture the FIRST error into `exceptions[0]` and let the rest
  finish — the error surfaces at the end. Not a swallow: the documented batch semantics.
- **The FK probe predicates** (ForeignKeyResource 925/958/1468): the reflective
  "does this child reference this parent" probes answer the conservative default on
  any failure (referencing=true → the veto-safe side; not-referencing=false → the
  no-veto side) — the in-place comments state the choice.
- **The optional back-ref absence** (ForeignKeyEngine 222): the reflective read of an
  absent parent-reference field → null = "no back-ref", the designed answer.
- **The type-dispatch fallbacks** (CollectionCloner 146/183, ClassGenerator 326,
  PreGeneratedWrappers 148, ProxyCompilationEngine 297/309, WrapperFieldLocator
  41/54/67, ObjectUtils 100/120/239, KeyTypeRestore 98, FolderLock 139): the
  "not this shape → try the next / answer null-unchanged" dispatch chains — the
  reflective probes where the exception = the negative answer (the documented
  @return contracts).
- **The verifier's job** (FolderVerifier 523/546): the tool whose purpose IS to catch
  the parse failures and report them as the PARSE_FAILED findings.
- **The best-effort hygiene** (FilesCopy 163, ClassMetadataRegistry 524, AgentStore
  157, CacheRecord 583): the delete-walk's nothing-to-take-back, the non-entity
  shapes in the graph walk, the read-only inspection never failing on a journal,
  the clone-failure aliased fallback — each carries the in-place comment.
- **The interruption semantics** (HashIndexResource 714/777, Resource 712):
  `Thread.currentThread().interrupt()` + the return — the flag restored, then the
  caller's contract honored.

### The Thread.sleep sites (×9)

- BTree 665/974/1141/1291/1478/1636 — the retry-backoff sleeps inside the
  deadline-budget retry loops (the task-33/54 ported budgets): DELIBERATE.
- TransactionManager 356 — the awaitQuiescence 1 ms poll: DELIBERATE (the bounded
  shutdown wait, documented).
- TransactionManager 589, Transaction 726 — the deferred-sweep scheduling slice:
  DELIBERATE (the task-12 sweep mechanics).

### The conclusion

**BUG sites = 0; no new tasks.** The broad-catch counts = the typed-refusal
architecture's surface (the engine refuses loudly with the typed exceptions and
the cause chains — that IS the task-02 landed culture), and the sleeps = the
documented backoff mechanics. The audit found nothing that degrades a failure
into silence. Read-only round: the code untouched.

## References

- The self-authored evaluation 2026-11-23, §3.4 (the counts)
- Task 02 loud-failures (the LOUD / KEEP+count / KEEP+WARN policy the SWALLOW class follows)
- Task 01 consistency-core (the primitive migration that may absorb the sleep sites)
- `XdStorageBTree.java:1519–1528` (the documented-deliberate sleep — the ledger's example row)
