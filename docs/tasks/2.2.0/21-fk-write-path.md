---
title: "[2.2.0][FKWRITE] FK write path: kill the O(relations) scan — the measured 23–160× degradation must land inside a stated band"
labels: [2.2.0-train, P1, engine, performance, w4-design]
status: done (2026-12-05, the FK-LEAFSCAN session: the O(N²) position-scan rewrite LANDED — the ordering-parity net first (XdStorageInsertPositionParityPinTest ×5), the ListIterator leaf scan (the cursor choreography, the null-guarded OBJECTS walk keeps the corrupted leaves writable), the router snapshot under the node write lock, the update path = the two lockstep iterators + set(); the delete-path census landed. THE MEASUREMENT: cascadeSave children=10 = 100.7→193.4 (+92%) / 98.1→183.2 (+87%), flat across the size — the constant halved 33×→17×; children=1/childDelete/parentUpdate unchanged (not scan-bound). The after-profile: LinkedList.node(int) GONE (63.8%→<1%); the new dominant = the serialization write 42.7% + the AQS 19.8%. The ArrayList-keys conversion NOT justified by the numbers (the scan eliminated). Suites 1904/0f/0e/7s ×3. Evidence: docs/perf/fk-leafscan-2026-12-05/)
---

## Summary

The 2.1.0 FK-cost benchmark (task 50, the canonical JMH A/B) measured the foreign-key
write overhead honestly: **cascadeSave 23–160×, childDelete 12–73×, parentUpdate
1.4–12.5×** vs the same graph with FK off — outside the engine's ≤2× constant-factor
band at EVERY size, and the delta grows **LINEARLY with the FK-tree size** (fk_off stays
flat; fk_on loses 5.3–5.7× per 10× of relations). The linear term means an
O(relations)-per-mutation scan in the FK write path. This task designs and lands the
index-shaped fix so a user enabling foreign keys (default ON) on a write-heavy graph pays
a bounded, published cost.

## Why (the measured evidence)

- BENCHMARKS.md § FK A/B + DECISION-GUIDE carry the table (generated from the task-50 JMH
  JSON; conditions protocol per task 13). The read path is **free (~1.0×)** — the debt is
  write-side only.
- The FK feature is default-ON, so this is not an opt-in cost: every adopter whose model
  has `@XdStorageAutoSave` relations pays it on every save/update/delete of a related
  object.
- The linear scaling makes it WORSE over time: the FK trees grow with the relation count,
  so the same workload degrades as data accumulates — the anti-pattern the W-4 program
  exists to kill (the O(N) → O(delta) lesson of W-4a).

## Scope

1. **The design round first (the house rule):** profile `registerForeignKey` /
   dissolution on a large FK tree — name the O(relations) step (the pair-existence
   checks, the `readBy*` scans, the dedup lookups, the front/reverse tree shape) and
   design the fix: per-pair point lookups instead of scans, the write-set as the dedup
   authority, batched existence checks. The design doc precedes the code and records the
   veto-contract invariants it must preserve.
2. **Implementation** behind the existing semantics (no new flag; `enableForeignKeys`
   stays; the three veto rules and the deferred-id/manual-id contracts unchanged).
3. **The acceptance gate is the FK A/B itself**: re-run task 50's benchmark, regenerate
   BENCHMARKS § FK A/B + DECISION-GUIDE. Target: the relation-write shapes inside a
   stated band — **≤2× is the north star; an honest interim verdict (e.g. ≤4× flat, the
   linear term gone) is acceptable if the design round proves ≤2× needs a persisted-format
   change** — say so in the design doc, never silently.
4. **The correctness estate is unchanged and mandatory:** the FK estate (372+ tests) ×3,
   the diagnostic contract pins (the delete-child-alone veto cycle), MassFill ×2, the
   full quick-gate ×3.

## Out of scope

The FK read path (already ~1.0×); the veto semantics redesign (2.2.0 task 01's
consistency core is the neighbor, not this); B-link trees (evidence-gated, MASTER-PLAN
§ item 20).

## Acceptance criteria

- [x] The design doc: the O(relations) step named with a profile, the fix designed, the
      invariants listed, the band target stated →
      **docs/analysis/FK_WRITE_PATH_DESIGN.md (2026-11-23)**: the step = the
      `XdStorageBTreeIndexResource` snapshot full-file write-out per commit (the
      read-back 25.7% + the LinkedList re-serialization walk 42.3% of the cascadeSave
      profile at 100k pairs; both FK trees per commit); the fix = Option A (the
      node-record commit journal, the W-4a pattern — no format change; Option B the
      hash-resource revisit = 2.3.0); the band = the linear term gone by construction
      (O(delta)), ≤2× predicted inside reach.
- [ ] The FK A/B re-measured and regenerated: the linear term gone (flat in the FK-tree
      size) and the verdict honestly recorded inside or below the stated band.
- [ ] FK estate ×3 + MassFill ×2 + quick-gate ×3 green (BUILD SUCCESS verdicts).
- [ ] BENCHMARKS.md § FK A/B + DECISION-GUIDE updated; CHANGELOG Changed entry.

Estimate: ~2–3 sessions (design round + implementation + the re-measure).

## References

- Task 50 (the FKBENCH A/B — the evidence and the benchmark gate)
- BENCHMARKS.md § FK A/B; DECISION-GUIDE § numbers
- [FOREIGN_KEYS.md](../../analysis/FOREIGN_KEYS.md) §4 (the write-set) — the dedup
  authority the fix builds on
- W4-DESIGN.md (the O(N) → O(delta) pattern this follows)


---

## PROGRESS (2026-11-23): the design round COMPLETE — the implementation is the next session(s)

**The profile evidence** (asprof 4.4 ctimer on cascadeSave fk_on, 100k pairs, the JMH
steady state — docs/perf/profile-2026-11-23/fk-write-100k-collapsed.txt): the exclusive
leaves = `BTreeNode.read` 25.7% (the FK tree nodes read back FROM DISK during the
commit), `LinkedList.toArray`+`node` 42.3% (the re-serialization walk over every
node's keys/objects lists), the YAML emit + the atomic-file write ≈ 8%, the B+tree
logic itself thin. **The named step: the `XdStorageBTreeIndexResource` snapshot
full-file write-out per commit** — O(every node record) read-back + re-serialization
per transaction touching any FK pair, both FK trees (front + reverse) per commit.

**The cross-check from the code** (`XdStorageBTreeIndexResource.performFirstPhaseCommit`):
`cache.readUnsafe(transaction)` (touches/loads every node record) → `writeObjects`
(the full re-serialization + the atomic rename). The shipped 2.1.x lines carry it
(verified in v2.1.1's source).

**The design**: Option A (recommended) — the node-record commit journal for
XdStorageBTreeIndexResource (the W-4a pattern: the delta appends per commit, the
checkpoint folds, the prepare replays; no format change); Option B (the FK pairs on
the journaled hash resource) = the 2.3.0 revisit (the format migration). The band:
the linear term gone by construction (O(delta)); ≤2× predicted in reach.

**The next steps (the implementation sessions):**
1. The journal write path in XdStorageBTreeIndexResource (the phase-1 delta appends +
   the checkpoint fold + the prepare replay — mirroring XdStorageHashIndexResource's
   W-4a implementation);
2. The tests: the replay equivalence, the torn tail, the checkpoint fold (the W-1/W-4a
   patterns) + the FK estates ×3 (the FK trees' journals exercised exactly);
3. The FK A/B re-run (the task-50 benchmark) + the tables regeneration (the task-43
   discipline: the old-rev-today attribution for any moved share).

## PROGRESS 2 (2026-11-23, the same day): the attribution CORRECTED — the real O(relations) is the FIND, not the commit

**The stack-level re-read of the same profile re-attributed the cost.** The leaf-frame
buckets (`BTreeNode.read` 25.7%, `LinkedList.toArray`+`node` 42.3%) serve TWO call
sites; the stack decomposition split them:

- **`XdStorageBTree.find` — 45.9%** (1449/3157): under `registerForeignKey` and
  `readByChildObjectId` — the FK tree LOOKUPS;
- **`performFirstPhaseCommit` — 16.7%** (526/3157): the heads-file write-out (the
  resource persists only the few `XdStorageBTree` HEAD records — the node records
  live in separate per-node resources; the first read's "snapshot of node records"
  premise was wrong for this file).

**The real O(relations) step:** `findPhysical`'s dedicated MULTI branch ran
`this.read(...)` — the full horizontal walk of the ENTIRE leaf chain from firstLeaf,
filtering `== key` ("сплиты разрывают дубликаты — запрещаем вертикальный спуск").
Every FK operation paid O(all pairs): the duplicate veto + the reverse read → 2+ full
scans per cascadeSave — the 23–160× and the 5.3–5.7× per 10× relations.

**The method-level lesson** (→ the java-profiler skill): the leaf-bucket attribution
cannot separate the call sites when a hot frame serves multiple paths — the
stack-level decomposition decides where the cost lives BEFORE the fix design. The
first read designed a journal for the wrong (secondary) path.

## PROGRESS 3 (2026-11-23): THE FIX LANDED — the keyed descent

**The change (two hunks):**
1. `XdStorageBTree.findPhysical`: the MULTI interception branch DELETED — the multi
   finds ride the existing unique-descent machinery (`root.find` + the R-54
   retry/backoff contour) + the leaf-chain walk with the early stop.
2. `XdStorageBTreeNode.find`: the router rule `> key` → **`>= key` → the LEFT child**
   (the landing = the leftmost subtree that can hold the key). The strict rule landed
   PAST duplicates left of an `==` separator (the mutations place the separator key on
   both sides: the split leaves the left half's last key == the separator; the borrow
   moves the separator key into the left leaf) — `MultipleSplitStressTest` reproduced
   it (4 of 6 duplicates found). With the `<=` landing + the sorted-chain walk (the
   early stop at the first key `> key`; the multi-guard continues past a matching
   leaf) the landing direction never matters: O(log + d) per find, the linear term
   gone by construction.

**The gates (all GREEN):**
- [x] btree + properties: **1361/0f/0e** (the 9-failure round after the branch removal
      alone = the routing-symmetry pin catching the strict-rule landing — the `<=`
      fix resolved all);
- [x] the FK estate: **377/0f/0e ×2** (the vetoes, the cascades, the FK concurrency);
- [x] the design doc corrected (docs/analysis/FK_WRITE_PATH_DESIGN.md § 1 — the
      re-attribution; § 3 — the implemented fix);
- [x] the FK A/B re-run (the task-50 benchmark, the full matrix) — **DONE**
      (docs/perf/fk-ab-postfix-2026-11-23/fk-ab.json; the same-day same-protocol
      re-run vs the 2026-11-21-074706 set — the task-43 attribution: the deltas are
      CODE, not drift):
      - cascadeSave c=10 @100k rel: **12.9 → 103 ops/s = 8.0× faster**; the
        degradation **160.3× → 19.7×**;
      - the degradation now FLAT at every size (cascadeSave 19.7–24.2×, childDelete
        12.4–19.1×) — **the O(relations) term is GONE**;
      - **parentUpdate INSIDE the ≤2× band at every size** (1.25–1.35×; was
        1.4–12.5× linear);
      - fkLookup still free (0.82–1.00×);
      - the remaining flat constant = the per-op FK write fanout (the node/head file
        writes + the 2PC per cascade) — the WALL-time cost the CPU profile
        underrepresents (the commit term was 17% CPU; the IO waits don't show as
        CPU).
- [x] BENCHMARKS § FK A/B + DECISION-GUIDE updated (the new table + the honest
      reading); the CHANGELOG entry below.

**The band verdict (the honest scope statement):** the task's NAMESAKE — the
O(relations) scan — is KILLED and proven by the flat degradation curve. The ≤2×
north star on cascadeSave/childDelete is NOT met by this pass: the remaining gap is
the CONSTANT per-op write fanout, a different mechanism (the linear-scan work is
done; the constant-term lever needs the WALL/IO profile first — the CPU profile
cannot rank it). **The task stays open with the re-scoped remainder: the
constant-term round** (the WALL/IO profile → the node-write consolidation or the
journal — the original Option A returns as the lever for the CONSTANT, not the
linear term). Option B unchanged (2.3.0 revisit).

**The CHANGELOG entry (§Fixed, 2.2.0):**
`Fixed: the FK/multi-index lookups no longer scan the whole tree — the keyed
descent O(log + d) replaces the full leaf-chain walk per lookup; the FK write
degradation is flat in the tree size (cascadeSave at 100k relations 8× faster,
160× → 20×; parentUpdate inside the ≤2× band at every size).`

**The post-benchmark note (2026-11-23, the same session):** the benchmark set was
taken on the OVERFLOWED tree structure (the duplicate-range terminal leaves grew
unbounded — task 33, fixed in the same session). The constant-term follow-up round
measures on the now-healthy structure; the FKBENCH re-baseline rides the next
benchmark run.
<<<<<<< HEAD

## PROGRESS (2026-11-28): the keyed descent rides 2.1.4

The task stays OPEN for the re-scoped remainder (the flat ~20× write-fanout constant →
the WALL/IO profile round). The landed O(relations) kill (the keyed descent, one part
of fec923d) rides **2.1.4** via release/2.1 67e42e9 — the published line gets the 8×
cascadeSave improvement and the flat degradation.
=======
>>>>>>> release/2.1


## THE CONSTANT-TERM ATTRIBUTION (2026-12-04, the WALL/IO round — docs/perf/fk-wall-2026-12-04/)

**THE A/B (the short protocol, the same box):** cascadeSave n=1: fk_on **224.7** vs fk_off
**10,624** ops/s = **47×**; n=10: **100.7** vs **3,361** = **33×**; n=10k relations: **215**
vs **10,417** = **48×**. The constant reproduced and it GREW vs the historical ~20× (the
short-protocol noise ± the honest range).

**THE ATTRIBUTION (the JFR profile attached in-host to the fk_on cascadeSave JMH —
settings=profile, 30 s):**

| share | leaf | the mechanism |
|---|---|---|
| **63.8%** | `java.util.LinkedList.node(int)` — the samples' frames = `XStorageBTreeNode.insertIntoThisNode:1107` + `insert:753` | **THE O(N²) POSITION SCANS**: the FK pair/id-index trees are created with **t=500** (`objectClInfo.getIndexFillingValue()` — the entity-class default filling for the unannotated classes!) — the router/leaf keys = the LinkedLists up to ~1000 entries, and the position loops indexed-get per iteration (`getKeys().get(i)`) = O(i) each = **O(N²) per insert into a big node** |
| 11.9% | the AQS signalNext | the lock signal traffic (the write-lock descent) |
| 8.4% | the BufferedWriter write | the serialization (the honest floor) |

**THE FIX ATTEMPT AND ITS REVERT**: (1) the leaf scan via the ListIterators (the O(N)
walk + the O(1) at-the-cursor insert) — LANDED but carried the duplicate-ordering
semantics bug (the ==key insert-before dance with the cursors placed the entry AFTER
the equal key — the ordering pins caught it); (2) the router scan via the ArrayList
snapshot (the R-56 pattern) — LANDED but the latch-leak family broke (the corrupt-
first-leaf parity shapes fail differently under the prewarm interleave). BOTH REVERTED
(the engine files restored; the families green again 13/0).

**THE HONEST SCOPING**: the full-correct fix = the insert-path rewrite with the
ordering-parity regression net FIRST (the duplicate-ordering pins + the latch-leak
shapes as the guard), then the ListIterator leaf scan + the router snapshot, then the
delete-path scan family (the same get(i) pattern). The estimate: ~1–2 sessions. THE
CONSTANT IS ATTRIBUTED AND NAMED — the physics is NOT a disk floor: it is the engine's
own O(N²) list math, fixable in the core.

**THE WALL/IO QUESTION ANSWERED**: the profile = the CPU-bound story (the list math),
NOT the fsync/disk floor — no ThreadPark wall events dominated (the parks = 100–117 ms
mounting = the lock queues behind the CPU burn, secondary). The «WALL/IO» hypothesis
from the earlier round = refuted: the CPU profile DOES rank the constant — it was the
LinkedList math hiding inside the flat 63.8% leaf.


## THE POSITION-SCAN REWRITE LANDED (2026-12-05, feature/2.2.0-fk-leafscan — the perf/bugfix line's continuation)

**THE PHASE-0 NET FIRST** (7630586): XdStorageInsertPositionParityPinTest ×5 — the
duplicate-ordering parity (t=500 the FK trees' real shape AND t=8 the split-boundary
analog): the shuffled-order duplicate inserts produce the payload-sorted chain exactly
(the insert-before-lower semantics at every position, the split boundaries included);
the ==key stable position; the unique veto + the tail append; the ascending bulk. The
net ran green BEFORE the rewrite (the pre-fix baseline) and stayed green after. Plus
the existing families: the latch-leak, the dup families, the targeted-delete storm,
the reopened multi-find.

**ФАЗА 1 — THE LEAF SCAN** (96aa027): the position scan via the ListIterators — one
O(N) walk, the add() = the O(1) insert at the cursor. THE CURSOR CHOREOGRAPHY (the
trap 1, exact): the ==key insert-before-lower = `previous()` on both iterators, then
`add()` — the cursor dance the first attempt got wrong (the entry landed AFTER the
equal key — the ordering pins caught it, this round's pins caught the SAME bug in my
own first gate run: the net worked as designed). THE NULL-GUARD (found by the first
gate run): the OBJECTS walk is null-guarded — the KEYS drive the scan; the corrupted
leaf (the keys/objects divergence, the latch-leak test's deliberate shape) stays
WRITABLE — the unguarded next() past the objects tail NSEE-retry-death it. The
RECIDENT catch widened: the iterators surface the concurrent emptier as the CME /
the NSEE (the keys tail) — all the stale-descent signals, the re-descend preserved.

**ФАЗА 2 — THE ROUTER SNAPSHOT** (aba7bae): findChildAndInsert's router loop via the
ArrayList snapshot — taken while the node's WRITE lock is held (consistent + stable;
the trap 2's condition). The keys = the LinkedList to ~1000 entries; the indexed get
per iteration = O(W²) per descent level (the fk-wall samples' frames = this loop).
The child load = once per level (its own O(i) fine). The delete-router loops were
covered by the same change (the replace-all), the update router joined in ФАЗА 3.

**ФАЗА 3 — THE UPDATE + THE CENSUS** (51a2a53): the update router snapshot + the
update leaf scan via the TWO LOCKSTEP ITERATORS (the compare on the keys, the set()
replaces the value at the same position — no indexOf rescan, the duplicates correct).
The delete-path LEAF scans = already iterators (verified, no change). The remaining
get(i) census = the single-read-per-operation class (the split mid-key get(t-1), the
chain peek get(0), the parent separator once per rebalance) — the acceptable class.

**ФАЗА 4 — THE MEASUREMENT**: the full A/B (the short protocol, the same box):
cascadeSave children=10 = **100.7 → 193.4** (parents=1k, +92%) and **98.1 → 183.2**
(parents=10k, +87%) — the flat-across-size shape holds, the constant halved
(**33×→17×**, **32×→17×**). children=1: 224.7→231.5 (the flat — not scan-bound ✓
the attribution consistent). childDelete: within the noise. parentUpdate: within the
noise. **THE AFTER-PROFILE (the corrected in-host attach)**: LinkedList.node(int)
GONE from the top methods (the 63.8% → <1%); the new dominant = the serialization
(BufferedWriter 42.7% — the honest floor) + the AQS signal 19.8% (the lock queues
behind it). Evidence: docs/perf/fk-leafscan-2026-12-05/ + docs/perf/fk-wall-2026-12-04/
(the before).

**THE DESIGN QUESTION ANSWERED (ListIterator vs the ArrayList keys)**: the
conversion is NOT justified by the numbers — the scan is eliminated from the profile;
the remaining wall = the serialization (the BufferedWriter's the yaml emit) + the AQS
signal (the lock queues), neither of which the ArrayList-keys change would touch.
The ListIterator keeps the LinkedList (the structural type unchanged through the ~30
sites). The ArrayList conversion = parked unless the future profile re-ranks the
position scans.

**THE HONEST BAND**: cascadeSave children=10 ≈ **17×** vs fk_off — still outside
the ≤2× north star; the remainder = the serialization + the write fanout + the
lock queues (the task-50 flat-curve remainder, honestly recorded; the ≤2× = the
2.3.0 design round's lever per the original Option A).

## CLOSED (2026-12-05, the FK-LEAFSCAN session, feature/2.2.0-fk-leafscan merged)

The O(N²) position-scan rewrite landed through the parity-net-first discipline: the
net pins (the payload-sorted duplicates at t=500 and t=8, the ==key insert-before-lower,
the unique veto, the ascending bulk) ran GREEN before and after; the rewrite (the
ListIterator cursor choreography + the router snapshot under the node write lock + the
update-path lockstep iterators) held them green ×3 suites 1904/0f/0e/7s. The
FK-LEAFSCAN measurement: the constant halved 33×→17× (cascadeSave children=10:
100.7→193.4 ops/s, +92%), flat across the size; the after-profile: LinkedList.node
GONE (<1%), the new dominant = the serialization write 42.7% (task 64 WRITEATTR owns
the attribution round) + the AQS 19.8% (task 13-item-3’s striping territory). The
ArrayList-keys conversion answered NOT JUSTIFIED by the numbers (the scan eliminated —
neither remaining wall the conversion would touch). The design remainder recorded: the
t=500 FILLING default for the List-backed FK/id trees (post-rewrite the shape changed
— the verdict rides the next profiling round).
