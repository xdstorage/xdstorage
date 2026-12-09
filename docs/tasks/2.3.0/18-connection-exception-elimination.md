---
title: "[2.3.0][CONNEXIT] Eliminate XdStorageConnectionException from the surface — the server-era vocabulary with one live throw site and zero external references"
labels: [2.3.0-train, engine, api, cleanup, agent-experience]
status: done (2026-12-09, implemented on main in the CONNEXIT commit; filed 2026-12-09 by the owner's word «заведи задачу на то чтобы избавиться от исключения
XdStorageConnectionException»; the map below = the audited main, 2026-12-09)
---

## Summary

`XdStorageConnectionException` is the server-era vocabulary fossil: an embedded
store has no connections — there is a folder, a lock, and files. The audited
main (2026-12-09) shows the class is nearly dead already:

- **ONE live throw site** in all of main: the backup destination read failure
  (`XdStorage.java` — «the backup destination ... cannot be read») — an
  honest IO failure mislabeled as a connection problem;
- **The collector loops give it no behavior**: the seven
  `conExceptions[]` collector arrays in `XdStorage.java` (the save/update/
  delete walks) catch it in a branch byte-identical to the sibling
  `XdStorageException` branch (the same `hasError` fast-path, the same
  collect-then-throw) — the special class carries no semantics;
- **Zero references outside main**: examples, tools, tests — none. No user
  code in the repository catches it; nothing extends it;
- The `throws` declarations decorate the internal
  `IXdStorageForeignKeyResource` (four methods) and the internal write paths —
  the contracts of a machine that no longer exists.

## The elimination plan

1. **Re-home the one live throw**: the backup destination failure →
   `XdStorageIOException` (the IO failure class exists; the message stays).
2. **Strip the special-cased collectors**: the seven `conExceptions[]`
   arrays and their catch branches — the parent `XdStorageException` branch
   already behaves identically; the loops shrink by a variable each.
3. **Strip the `throws` decorations**: `IXdStorageForeignKeyResource` and the
   internal write-path contracts lose the `XdStorageConnectionException`
   clause (the parent exception clause covers).
4. **The class itself**: `@Deprecated(forRemoval = true)` with the javadoc
   naming the replacement (`XdStorageIOException` for the IO failures,
   `XdStorageException` otherwise) — NOT a hard removal in a minor train: an
   external catch block (unknown to us) must keep compiling and keep being
   dead-correct, because after step 1 nothing throws it.
5. **The surface pin update**: the EXSURF exception-family pin (task 78's
   surface contract) drops the class from the live family list and gains a
   pin asserting nothing in main throws it anymore (the grep-in-a-test — the
   regression guard against the vocabulary crawling back).

## The risks (all small, all named)

- An external user's `catch (XdStorageConnectionException e)` keeps compiling
  and keeps working (it catches nothing — the class is never thrown after
  step 1). The deprecation guides them to the new catch.
- The binary-compat purists: the class's removal from a jar breaks the
  linkage only if someone INSTANTIATES or CATCHES it — same answer, the
  deprecation window covers it.
- The seven loop sites must keep the identical fast-path behavior after the
  branch merge — the save/update/delete suites ×3 are the gate.

## The acceptance

- `grep -rn XdStorageConnectionException src/main/java | grep -v exceptions/`
  returns only the `@Deprecated` class file;
- the full suite ×3 green (the save/update/delete loops covered by the
  EXSURF + WRITE220 estates);
- the backup failure cell re-verified: the torn/unreadable destination →
  `XdStorageIOException` with the same message (the red-before pin flips the
  expected class).

## Effort

~0.5 session: one re-homing, seven mechanical loop cleanups, the contract
strips, the pin update.

## References

- docs/tasks/2.3.0/12 (APPASKS) — the exception-surface honesty family
  (A-1/A-2 the loudness items live there);
- docs/EXPERIENCE-APPS.md § the exception surface — the designed surface
  this class pollutes;
- the 78 EXSURF round — the surface pin to update;
- GUIDE § the exception hierarchy — the table row to drop.
