# SIDELOAD — the sidecar under load (2026-12-22)

An outside load test of the HTTP sidecar (`xdstorage sidecar <folder> --write`, 2.3.0 from
`main` bf02ac1b) on a MacBook (macOS, JDK 21), with the client
[`scripts/sidecar-load.py`](../../scripts/sidecar-load.py) — standard-library Python, one
keep-alive connection per client thread. Every write the server acknowledged was recorded and
read back at the end; the folder was checked with `verify` after each run.

## What was run

| Phase | Shape |
|---|---|
| sequential | 2,000 single `save` of `TaskEntry` |
| parallel | 8 × 1,000, 32 × 125, 128 × 31 single saves |
| mixed | 16 writers + 16 readers for 20 s; every read is an id the server just acknowledged |
| batches | one request each: 100, 1,000, 10,000, 50,000 records |
| one hot record | 32 clients × 50 `update` of the same id |
| bad input | malformed JSON, empty body, unknown class/op/field, wrong type, duplicate slug, missing ids, a 1 MB title, an unknown route |

## Results

| Phase | Throughput | p50 | p99 | max |
|---|---|---|---|---|
| sequential (fresh base) | 58 ops/s | 16 ms | 40 ms | 132 ms |
| 8 clients | 17.7 ops/s | 411 ms | 1.1 s | 1.8 s |
| 32 clients | 8.3 ops/s | 3.5 s | 7.3 s | 51 s |
| 128 clients | 987 of ~3,950 requests hit the 60 s client timeout | | | |
| batch 50,000 records | 6,600 records/s (7.5 s) | | | |
| one hot record, 32 clients | 6.6 ops/s, 1,600/1,600 ok | 3.8 s | 19 s | 87 s |

**Integrity — clean.**
- 78,206 acknowledged writes, all read back with the right slug; **0 lost**.
- `verify` after the runs: OK, 0 findings (12,536 files); the first run's folder is OK too.
- Every bad input got a 4xx JSON answer; the server stayed healthy.
- 148 records were never acknowledged. These are writes whose client gave up at the 60 s timeout and which the server committed later (in-doubt writes, see S3), not an engine defect.

## Findings

| # | Finding | Status |
|---|---|---|
| S1 | **The documented launch path is ~50× slower per request.** The JDK `HttpServer` keeps Nagle on unless `sun.net.httpserver.nodelay` is set before its classes load, so every request waits for the client's delayed ACK. A by-id `/read` took 75 ms instead of 1.5 ms. The launcher scripts set the flag (43 SIDEWALL), but the command in AGENTS-GUIDE (`java -jar xdstorage-tools.jar sidecar …`) does not. | **fixed in this PR:** `XdSidecar.start` sets the property; an explicit operator value wins. Measured 2 ms with no flag. |
| S2 | **The cost of a single write grows with the base, through the full-text catalogue.** In-handler `write=` time per phase: 16 ms (≤ 2k records), 56 ms (2k–10k), 119 ms (10k–14k), ~150 ms (14k–17k), ~165 ms at 78k. Common or unique words and hot or empty index keys make no difference. A JFR profile of the write loop shows the time spent cloning and YAML-rewriting one large map, the FTS term catalogue: `XdStorageStringTermsCatalogue-fts-fulltext-catalogue.yaml` is **31.6 MB** at 78k records. That is task 74's write amplification: L0 (batch) and L1 (prefix cap) have landed, the L2 delta segment has not. So the published "size-independent ~520 ops/s" holds for classes without FTS fields. `TaskEntry`/`DocumentEntry`, the agent-memory classes, have them. On this Mac, single writes went from 58 ops/s on a fresh base to ~6 ops/s at 78k. | open — the L2 delta segment (74-l2-delta-segment) is the fix that matters for agent memory, where notes arrive one by one |
| S3 | **No admission control.** The executor is inline: one request at a time, by design, since the engine binds the transaction to the thread. Parallel clients therefore only queue, and the queue is unbounded: at 32 clients max latency was 51 s, and at 128 clients a quarter of the requests timed out. A request whose client already gave up is still executed. 148 such writes were committed after their client stopped waiting. The retry then failed with "the unique index 'by_slug' … already holds" rather than duplicating, but only because `slug` is unique. | open — (a) a bounded queue that answers `503` + `Retry-After`; (b) an idempotency key on `POST /write` (a client request id remembered for a while) so that a retry after a timeout is safe for every class |
| S4 | **`/read` by id exported the whole class per call.** `XdMemoryOps.readById` loaded every record, mapped it to JSON, and scanned for the id: 0.66 s per read at 78k records (even repeated reads of the same id), mostly allocation and GC. | **fixed in this PR:** a direct load through the id index, 4–8 ms at 78k (the first cold read 0.28 s), a miss 3 ms. `readRange` and `recent` still use the full-export pattern (`readRange`'s javadoc says "without the full export"). open |
| S5 | **Error messages for two bad inputs leak Java internals.** An empty body answers `Index 0 out of bounds for length 0`. An unknown `op` answers `For input string: "null"`: the op is not validated, and the id parse fails first. A 1 MB title is accepted; there is no request-size cap. | open — validate `op` first ("unknown op 'explode' — save/update/delete"); map an empty body to "the body is empty"; consider a body cap |

A note on the published walls ("~600 ops/s at 8–16 parallel writers", 43 SIDEWALL). Because the executor is inline, parallel clients cannot add throughput. The drop across our phases is S2, the base growing during the run, not contention: the in-handler times rise the same way.

## Reproduce

The folder must declare `io.github.xdstorage.model.TaskEntry`. Any KB base does; for a fresh
folder, save one `TaskEntry` through the engine first, which writes `MODEL.yaml`.

```
java -jar xdstorage-tools.jar sidecar <folder> --port 18097 --write
python3 -I scripts/sidecar-load.py --base http://127.0.0.1:18097 --acked-file acked.json
```

`--quick` runs a smaller pass. The exit code is 1 when an acknowledged write is lost. Phantoms (in-doubt writes after a client timeout) are reported but do not fail the run.
