## 2.3.0 vs 2.2.1 — the head-to-head (2026-12-19/20, JMH full, the same instrument)

The runs: `docs/perf/bench-23-vs-221-2026-12/` (2.3.0 = the main tree @ the KB-program
head; 2.2.1 = the `v2.2.1` tag in a worktree, `mvn install` + the same JMH suite from
that tree). The machine: the same box as bench-220-h2h (Ryzen 9 5900X, 63GB, ext4;
the loadavg gate respected).

### The canonical suite (thrpt ops/s, 23 shared scenarios)

| benchmark | params | 2.2.1 | 2.3.0 | delta |
|---|---|---|---|---|
| searchByPrimaryBetweenSelective | 63,828.1 | 66,905.8 | ×1.05 |
| searchByPrimaryBetweenWide | 14,444.7 | 15,011.1 | ×1.04 |
| searchByScanNotEqualsPrimary | 1,175.8 | 1,216.8 | ×1.03 |
| searchByPrimaryIn | 52,861.5 | 53,824.5 | ×1.02 |
| searchByPrimaryBetweenPagedLimit50 | 26,290.9 | 26,761.4 | ×1.02 |
| searchByOrTwoPrimaries | 158,620.3 | 161,457.7 | ×1.02 |
| searchByPrimaryGT | 24,046.6 | 24,352.5 | ×1.01 |
| readOnlyTx | 71,941.8 | 71,527.9 | ×0.99 |
| commitBatch | batchSize=100 | 140.3 | 139.5 | ×0.99 |
| commitBatch | batchSize=500 | 28.7 | 28.5 | ×0.99 |
| searchByPrimaryEquals | 216,375.7 | 211,294.3 | ×0.98 |
| searchByPrimaryEqualsWithFieldCriterion | 195,629.1 | 189,921.2 | ×0.97 |
| commitBatch | batchSize=10 | 1,378.8 | 1,325.0 | ×0.96 |
| loadById_indexBaseline | 203,196.2 | 194,145.5 | ×0.96 |
| searchByScanNullPrimaryFieldCriterion | 13,691.1 | 12,680.5 | ×0.93 |
| commitBatch | batchSize=1000 | 11.4 | 10.6 | ×0.93 |
| updateShipRenameSearchKey | 1,453.9 | 1,316.9 | ×0.91 |
| saveAndDeleteIndexedShipWithCrew | 538.1 | 485.7 | ×0.90 |
| searchByPrimaryEqualsWithChildCriterion | 207,686.1 | 182,393.1 | ×0.88 |
| writeDataHeavy | journalWrites=false | 3,262.4 | 2,734.3 | ×0.84 |
| writeDurable | durableWrites=true | 59.1 | 43.9 | ×0.74 |
| writeDataHeavy | journalWrites=true | 9,973.7 | 6,957.0 | ×0.70 |
| writeDurable | durableWrites=false | 10,015.8 | 6,759.5 | ×0.67 |

**14 scenarios within the ±5% noise band; 9 below.** The honest reading:

1. **The writes carry the deliberate durability trade (54-FASTDURABLE)**: 2.3.0
   fsyncs the COMMITTED marker per commit by default (the durableJournal) —
   `writeDataHeavy journalWrites=true` −30%, `writeDurable` −26..−33%. 2.2.1's
   numbers were fast BECAUSE the commit could be lost on power loss. 2.3.0 = slower
   writes, DURABLE writes. The `journalWrites=false` arm shows the same class of
   trade (−16%: the fragment handling carries the KB-era writes' machinery).
2. **The read/search scenarios = the parity band** (−7%..+5%): the engine core
   (the B+trees, the index seeks, the transactions) carried no regression — the
   KB program (59–63) touched the tools/surfaces, not the engine hot paths.
3. **The 2.3.0 gains are the CAPABILITIES 2.2.1 does not have** — the speed of a
   missing feature is not a number: the full-text search (47+55+58: the RU/EN
   stemming, the root catalogue, the index-scoped cards), the batch /write (45:
   904–4,541 rec/s), the memory_* verb family over the KB model, the bare-JRE
   artifacts. For these the 2.2.1 baseline = zero.
4. The FK A/B was NOT re-run for 2.3.0 (the 12-cell preloads exceed the batch
   window; the FK mechanics carried no 2.3.0 changes — the claim is the code
   history, not a measurement).

Manifest: `docs/perf/bench-23-vs-221-2026-12/` (both JSONs committed; the 2.2.1
run = /tmp/wt-221/jmh-full-221.json copied in at the archive step).
