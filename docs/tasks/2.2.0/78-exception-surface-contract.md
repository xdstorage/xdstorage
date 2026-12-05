---
title: "[2.2.0][EXSURF] The exception-surface contract: save/update/load/delete throw ONLY XdStorageException, commit throws ONLY XdStorageRuntimeException, the collection loads NEVER return null — guaranteed and pinned"
labels: [2.2.0-train, P0, engine, api-contract]
status: done (fixed 2026-12/06, feature/2.2.0-exsurf: the two-bucket contract enforced at the provider proxy; the type tree consolidated under the checked root; the census classified; the pins 11/11 red-before→green; the suite 1990/0f/0e/9s ×3; javadoc -Prelease clean)
---

> The maintainer's demand: «в try-catch блоках нам нужно обрабатывать однозначные исключения... библиотека должна гарантировать это». The recon already found the leaks: XdStorage:213/227 raw IllegalArgumentException on a null tx, ForeignKeyChangeRegistry raw RuntimeException(e) ×4+, the codegen ISE reachable through the first save)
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

---

## PHASE 0 — THE AUDIT (2026-12/06, feature/2.2.0-exsurf)

### The type-tree findings (what breaks the contract structurally)

| Type | Today | The contract consequence | The decision |
|---|---|---|---|
| `XdStorageException` | `extends Exception` | the checked bucket root | unchanged |
| `XdStorageConnectionException` | `extends Exception` — NOT under the root; 16 throws-clauses on `XdStorage` alone declare BOTH checked types | the signature guarantee ("ONLY XdStorageException") fails on the signatures | **re-parent under `XdStorageException`** + collapse the dual throws clauses (the catches of ConnectionException keep compiling; source-compatible) |
| `XdStorageReferenceInvisibleException` | `extends XdStorageException` | ✓ | unchanged |
| `XdStorageTrustBoundaryException` | `extends XdStorageRuntimeException` — the trust refusal reaches the writes (the gate sites in the save paths) | through-operations → must arrive checked | **re-parent under `XdStorageException`** (the documented trust refusal = the operation refusal; the type survives at the facade for the consumers' catch sites) |
| `XdStorageWrapperGenerationException` | `extends XdStorageRuntimeException` — the codegen family reachable through the FIRST save (the JRE flow) | through-operations → must arrive checked | **re-parent under `XdStorageException`** (the direct codegen tooling flows adjust their catches; the type survives) |
| `XdStorageIOException` | `extends RuntimeException`, used across 14 main files (the internal IO layer throws it from non-declaring methods) | re-parenting = CHECKED-ification of every internal throw site = massive internal churn | **KEEP unchecked internally; the facade boundary wraps the escapes** into `XdStorageException(cause)` |
| `commitTransaction` | declares `throws XdStorageException` — **a DEAD clause**: the transactions manager's commit path declares no checked throws | the commit bucket = ONLY unchecked | **drop the dead clause**; the null-tx guard (:213) → `XdStorageRuntimeException` |
| `rollbackTransaction` | no checked clause; the null-tx guard (:227) = raw IAE | the rollback bucket = the decision of this sweep | **the unchecked bucket, documented**: `ONLY XdStorageRuntimeException`; the guard retyped |
| `ensureOpen()` (the closed-storage refusal) | `XdStorageRuntimeException` | the SHUTCKPT refusal type = **already matches** the unchecked bucket | document, no change (the task's "если тип совпадает, только задокументируй") |

### The census: all 39 grep sites classified (38 active + 1 commented)

**AGENT-SURFACE — the named exception group (11)** — `XdAgentJson` IAE ×11
(:87, :258, :266, :283, :291, :332, :338, :362, :370, :381, :398): the agent facade's
own malformed-input contract (the JSON parse/fill failures). NOT the storage
operation surface — documented as its own bucket (IAE for the caller's malformed
input), out of the operation guarantee's scope.

**INIT/BUILDER-TIME — the named exception group (7)** — before any storage operation
exists:
- `XdStorageConfig` IAE ×6 (:421, :434, :447, :498, :524, :538) — the config builder's
  validation; the throw happens at the builder calls, before `XdStorageProvider`.
- `XdStoragePreGeneratedWrappers` ISE :179 — the pregeneration TOOL's manifest read
  (the build-time flow, not a storage operation).

**OPERATION-REACHABLE (20)** — every site traced to its public entry points; the
fixes at these sites (in place, cause-chained — one layer, no double-wrap):
| Site | Today | Reached through | Fix |
|---|---|---|---|
| `XdStorage:213` | IAE (null tx) | `commitTransaction` | → `XdStorageRuntimeException` (the commit bucket) |
| `XdStorage:227` | IAE (null tx) | `rollbackTransaction` | → `XdStorageRuntimeException` (the rollback bucket, documented) |
| `XdStorageForeignKeyChangeRegistry` RE(e) ×7 (:217, :259, :301, :383, :422, :462, :519) | raw `RuntimeException(e)` (the interrupted/failing async FK steps) | save/delete (the FK processing paths) | → `XdStorageException(msg, e)` (the host paths declare it) |
| `XdStorageForeignKeyResource` RE(e) ×6 (:691, :726, :751, :784, :809, :827) | raw `RuntimeException(e)` (the commit-phase waiter callbacks) | commit (the FK commit phases) | → `XdStorageRuntimeException(msg, e)` (the commit bucket) |
| `XdStorageObjectUtils` NPE ×2 (:67, :68) | raw NPE (the internal defensive guards) | unreachable through the facade AFTER the facade-level null validation (the operations' null-object/null-tx guards fire first) | the facade guards added (XdStorageException); the util guards stay as the internal defense |
| `XdStorageResource:160` | ISE (the W-4d disk-anchored reload failure) | the eviction-reload path inside the reads | → `XdStorageException(msg, e)` (the host declares it) |
| `XdStorageSimpleWrapperClassCodeGenerator:129` | ISE (the wrapper generation failure) | the FIRST save (the JRE flow — the codegen at the class registration) | → `XdStorageWrapperGenerationException` (checked after the re-parent; the semantic codegen type) |
| `XdStorageClassGenerator:80` | RE (the transactional classloader init) | the FIRST save (the classloader init on demand) | → `XdStorageWrapperGenerationException(msg, e)` (checked after the re-parent) |
| `XdStorageObjectUtils:409` | commented out | — | not a site (excluded from the count) |

### The null-vs-empty sweep

- The facade's single `return null` (`XdStorage:1856`) = the private helper
  `stripBaseSuffix` — not a public method. **ZERO public collection-returning
  methods return null** — the loads/finds/count build and return the concrete
  collections. Cell (3) = already green; the pins lock it (ASSERT NOT NULL +
  size==0 on every collection-returning public).
- `load(Class, id)` returning null for a missing id = the documented single-object
  contract (null = no record; not a collection method) — outside cell (3).

### The commit-bucket verification (SHUTCKPT-51)

`ensureOpen()` = `XdStorageRuntimeException("storage … is shut down …")` — the
SHUTCKPT commit-refusal family ALREADY throws the unchecked contract type. The
manager's commit path declares no checked throws. **The type matches — only
documented** (the task's "если тип совпадает, только задокументируй"). The dead
`throws XdStorageException` clause on `commitTransaction` is dropped.

### The rollback-bucket decision (the sweep's outcome)

`rollbackTransaction` = **ONLY `XdStorageRuntimeException`** (unchecked, same
bucket as commit): the guard retyped, the checked internal escapes (if any) wrapped
cause-chained at the entry. The consumer's `finally { tx.rollback(); }` never masks
the original failure with a checked exception.

### The facade-boundary discipline

The wraps live at the census sites (one layer each) + the facade-level null
validation on the operations (the null-object/null-tx guards → `XdStorageException`
before any engine entry). NO blanket catch-and-wrap on every facade method (it
would double-wrap the already-checked escapes and hide the deliberate runtime
types' semantics); the signature test (a) + the behavioral probes (b) are the
guarantee's enforcement.

## References (the phase-0 tail — kept from the original filing)

---

## PHASE 1–4 — THE RESOLUTION (2026-12/06, feature/2.2.0-exsurf)

### The enforcement architecture

**The one-point boundary**: `XdStorageProvider` wraps every storage instance at creation in
`XdStorageExceptionSurface` (the JDK-proxy InvocationHandler — one instance, one proxy for the
registry's life):
- **the operations** (everything except the lifecycle) — any runtime/checked-non-bucket escape
  wraps into `XdStorageException(operation + " failed: " + cause-message, cause)`; the
  already-checked failures (the named subtypes) pass UNCHANGED — single wrap, the outermost
  layer;
- **the unchecked bucket** = `commitTransaction`/`rollbackTransaction` (the contract line 2) +
  the lifecycle `beginTransaction`/`shutdown`/`close` (the sweep's decision: a consumer's
  finally-rollback/shutdown never masks the original failure with a checked exception) — the
  runtime escapes normalize into `XdStorageRuntimeException`, the `XdStorageRuntimeException`s
  pass;
- the JVM `Error`s pass untouched.

Why the proxy and not the per-method wraps: ~60 public methods × the extraction churn vs ONE
handler; the complete guarantee for the FUTURE leaks (a new engine throw cannot break the
surface); zero double-wrap (the handler is the outermost layer by construction). The price = one
reflective hop per facade call (the operation cost dwarfs it — noted for the perf ledger).

### The fixes landed

1. **The type tree**: `XdStorageConnectionException`, `XdStorageTrustBoundaryException`,
   `XdStorageWrapperGenerationException` → `extends XdStorageException`; the dual throws
   clauses collapsed across 27 files (+ the multi-catch normalizations, + the generated-wrapper
   template — the generated `catch(Connection | Exception)` would not compile after the
   re-parent). The generated wrappers' lazy-load catch = the base type now.
2. **The commit bucket**: the dead `throws XdStorageException` on `commitTransaction` dropped
   (the manager's commit path declares no checked — the clause was unreachable); the null-tx
   guards (:213/:227) → `XdStorageRuntimeException`.
3. **The census retypes**: the FK change-registry ×7 + the FK resource ×6 raw
   `RuntimeException(e)` → `XdStorageRuntimeException(msg, e)`; the codegen
   `ISE`/`RuntimeException` → `XdStorageWrapperGenerationException` (the checked chain through
   the generator SPI — the AOT tool catches it into its own IOException bucket; the OPEN-time
   supply check wraps into the unchecked open bucket — the lifecycle). The ObjectUtils NPE
   guards stay (the internal defense — the facade/proxy covers the caller-facing nulls).
4. **The null-vs-empty**: zero violated cells found (the sweep's result); the pins lock it.

### The pins (XdStorageExceptionSurfaceContractTest ×11)

Red-before (the run on the pre-fix tree): 3 red — the signatures (the 18 dual clauses on
IXdFileStorage), the type-tree (3 re-parents missing), the closed-storage save (unchecked).
Green after: 11/11. The families: the signatures (a) ×2 (the iteration = getDeclaredMethods,
NO order assumption), the type-tree ×1, the behavioral (b) ×5 (the closed-storage save/commit,
the null-tx through save, the null-object, the FK veto at commit), the empty collections (c) ×2,
the rollback flow (d) ×1.

### The consciously flipped tests (the old-type expectations through the surface)

| Test | Was → Became |
|---|---|
| `XdStorageTransactionTest.testTransaction_CommitRollback_WithNull…` | IAE → `XdStorageRuntimeException` (the commit/rollback null-tx = the unchecked bucket) |
| `XdStorageBackupToTest` ×4 (the closed-storage backup/begin) | `XdStorageRuntimeException` → the checked bucket for backupTo; `beginTransaction` stays unchecked (the lifecycle) |
| `XdStorageS4LifecycleTest.testUseAfterShutdownFailsLoudly` | the raw RuntimeException → `XdStorageException` for save-after-shutdown (the operation bucket) |
| `XdStorageS4LifecycleTest` readField + `XdStorageResourceRetentionTest.managerOf` | the reflection now unwraps the proxy to the raw impl (the fields live on XdStorage) |
| `XdStoragePowerLossRecoveryMatrixTest.tornIdIndexTreeFailsLoud` | the accept-mode's raw-NPE rough edge → the wrapped `XdStorageException` (the contract removes the raw escapes; the marker text updated) |
| `XdStorageRangeSearchQueryTest.mixedTypeFailsLoudly` | the range loudness RE → `XdStorageException` (the operation bucket; the helper unwrapped) |
| `SearchGuideExamplesTest.enumRangeBoundsAreNotServed` + the guide block | the range-gate asserts RE → `XdStorageException` (the sync) |
| `XdStorageWrapperJavaBeansContractTest.simpleWrapperGenerationWithoutObjectIdFailsLoudly` | ISE → `XdStorageWrapperGenerationException` |
| `XdStorageChildSearchJoinMatrixTest.childAloneDeleteRefusedByForeignKeyVeto` | unchanged (the FK veto at commit = the unchecked bucket — the contract confirms it) |

The manager-level tests (`XdStorageTransactionTest.testStartCriticalSection…` and the manager's
own null-guards) = the INTERNAL surface — NOT the facade contract; unchanged (the sweep's
scope line).

### The gates

- The full suite: 1990 tests / 0f / 0e / 9s — ×3 BUILD SUCCESS (the rounds 4–6; the flip
  inventory came from the rounds 1–3: 13 failures → 6 → 4 → 0).
- `javadoc:jar -Prelease`: BUILD SUCCESS, 0 warnings.
- The checkstyle gate green at every commit step.
