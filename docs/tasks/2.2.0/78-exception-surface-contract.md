---
title: "[2.2.0][EXSURF] The exception-surface contract: save/update/load/delete throw ONLY XdStorageException, commit throws ONLY XdStorageRuntimeException, the collection loads NEVER return null — guaranteed and pinned"
labels: [2.2.0-train, P0, engine, api-contract]
status: open (2026-12/06: filed from the maintainer's contract demand — «в try-catch блоках нам нужно обрабатывать однозначные исключения... библиотека должна гарантировать это»; the recon already found the leaks: XdStorage:213/227 raw IllegalArgumentException on a null tx, ForeignKeyChangeRegistry raw RuntimeException(e) ×4+, the codegen ISE reachable through the first save)
---

## Summary

The library must guarantee an **unambiguous exception surface** so the consumer's
error flow (catch → rollback) works by contract, not by archaeology:

1. **`save` / `update` / `load` / `delete`** (and the read family: `find` / `count` /
   the search loads) throw **ONLY `XdStorageException`** (checked).
2. **`commit`** throws **ONLY `XdStorageRuntimeException`** (unchecked); the
   rollback's bucket is decided by the same sweep and documented.
3. **Every collection-returning load/find returns an EMPTY collection when nothing
   matches — never `null`.**

The two-type model exists (`XdStorageException extends Exception`,
`XdStorageRuntimeException extends RuntimeException`) but the guarantee does not hold
today: the recon found raw `IllegalArgumentException` escaping the facade
(XdStorage.java:213/227 — a null-transaction argument), raw `RuntimeException(e)`
wraps in the FK change registry (×4+ — InterruptedException handling), and
`IllegalStateException`/`RuntimeException` in the wrapper codegen reachable through
the first save. The total raw-throw census in src/main = **39 sites**.

## Why

- The consumer's documented error flow (EMBEDDING/GUIDE) is catch → rollback; an
  ambiguous surface means a consumer catching `XdStorageException` still dies on the
  unchecked leaks, and a consumer catching `Exception` cannot tell a storage failure
  from a programming error.
- This is the pre-release moment: retyping/wrapping the escapes is a breaking
  change that is free NOW and expensive after 2.2.0 ships.
- The null-vs-empty guarantee is the agent-story baseline: a null from a load is a
  silent NPE at the consumer's dereference — the house principle forbids silent.

## Scope

1. **The audit table** (the deliverable in this file): every public facade method
   (IXdFileStorage/XdStorage — the storage, the search, the structure, the FK
   surfaces) → the declared `throws` + the ACTUALLY reachable escape classes (the
   raw-throw census traced to its public entry points; the 39-site list classified:
   reachable-through-operations / init-time-only / builder-time-only).
2. **The contract pins** (red-before where today violates):
   (a) the signature test — the checked bucket declares ONLY `XdStorageException`
   (mechanically, over the interface);
   (b) the behavioral probes per failure family (the null args, the closed storage,
   the corrupted folder, the FK veto, the trust refusal) — the exact thrown type
   asserted;
   (c) the empty-collection test for EVERY collection-returning method;
   (d) the ROLLBACK-FLOW pin: after ANY failed operation inside a transaction, the
   transaction remains rollback-able cleanly (the consumer's catch → rollback flow
   works end-to-end).
3. **The fixes**: the wrap points at the facade boundary — the internal raw
   RuntimeException/IAE/ISE reachable through the operations wrapped into
   `XdStorageException`, cause-chained (the Throwable cause discipline: the
   null-cause/initCause trap); the commit path = the XdStorageRuntimeException-only
   surface; the init-time/builder-time throws (the config builder's IAEs, the
   codegen at the class-registration) classified in the contract table — the
   documented exceptions to the operation contract, each named explicitly.
4. **The docs**: EMBEDDING the exception contract table (the method → the type);
   the GUIDE references; the CHANGELOG [Unreleased] entry (the hardening note —
   pre-release breaking, the consumers catching Exception unaffected).
5. The PROPTEST estate reuse: the no-tx sweep and the seed-model harness extend to
   the contract probes where natural.

## Out of scope

The JVM `Error`s (never promised); the internal try-catch hygiene beyond the public
surface (the DEGPATHS-46 ledger owns the swallow audit); the FK veto message text.

## Acceptance criteria

- [ ] The audit table committed: every public method → the declared + the reachable
      throws, the classification per raw-throw site.
- [ ] The contract test green: the signatures (a), the behavioral probes (b), the
      empty collections (c), the rollback flow (d) — red-before for every violated
      cell.
- [ ] The raw-throw census: every site classified; the operation-reachable sites
      wrapped cause-chained; the documented exceptions named in the contract table.
- [ ] EMBEDDING contract table + the CHANGELOG entry; the task status flipped with
      the numbers; the full suite ×3 (the ×3 = the train-final pass).

Estimate: ~1–2 sessions.

## References

- The exceptions package (the two-type model), XdStorage.java:213/227 (the IAE
  leaks), XdStorageForeignKeyChangeRegistry (the RuntimeException(e) wraps), the
  codegen ISE (the first-save reachability — the JRE flow).
- PROPTEST (the seed-model harness + the no-tx sweep pin — the estate to extend),
  SHUTCKPT-51 (the commit-refusal type — verify it matches the unchecked bucket),
  DEGPATHS-46 (the swallow ledger — the adjacent hygiene).
- EMBEDDING (the error-flow documentation to update).
