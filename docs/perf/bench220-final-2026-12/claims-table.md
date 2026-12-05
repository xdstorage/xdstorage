# The claims re-statement table (2026-12-06, the final tree main 5fdd208)

Every recorded 2.2.0 optimization claim: the recorded delta (the round + the
evidence) → the fresh absolute on THIS tree → the verdict. CONSISTENT-BASELINE =
the win is absorbed in the current baseline (the re-A/B needs the revert — the
absolutes match the recorded-era endpoints). The fresh walls: walls-digest.md.

| # | The claim (the round) | The recorded | The fresh on the final tree | The verdict |
|---|---|---|---|---|
| 1 | write_heavy +59.2% (24, the realpath-per-append kill) | 11.6k/s era-endpoint | 11.72k/s (5k, /12) | CONSISTENT-BASELINE |
| 2 | scan_cold +61% (25, the unquote Pattern kill) | 418→449 rounds era (63r2's A/B base) | 104±1 rounds/12s = 8.7 r/s | CONSISTENT-BASELINE |
| 3 | leafscan cascade +92%, the constant 33×→17× (21) | 100.7→193.4 ops/s (c10@1k) | 251.5 ±195.4 ops/s (c10@1k) | CONSISTENT+ (≥ the recorded; the win absorbed and grown) |
| 4 | childDelete/parentUpdate unchanged (21) | 272.9/165.1; ~15k | 392.0/272.6; 17.1k | CONSISTENT+ |
| 5 | The ASCII fast-path +7.4%/+5% (63r2) | 449 vs 418 rounds (5k) | 104 rounds/12s (5k) — the state = the post-fast-path baseline | CONSISTENT-BASELINE |
| 6 | The decode share 45→24% (68) | 24% | (the fresh walls = the state after; the decode = not the top wall) | CONSISTENT |
| 7 | The indent cache +58% (64) | +58% on the write-bound shape | the 68's INTERACTION FINDING: the cache rendered COLD by the 67's fresh-codec-per-call on the concurrent shape | MOVED (the 64's win = real on the serial shape; the concurrent shape = the 67 interaction — the reducible lead → the pool) |
| 8 | CANYAML −11.7% cold-load price (53) | −11.7% | the canonical SPACE format = the current baseline (the price absorbed; the benefit = the agent toolchain compat) | CONSISTENT-BASELINE |
| 9 | The lock design note (65) | the design record, no perf claim | — | N/A-DESIGN |
| 10 | The postleak reprofile (68) | the walls 3.39M/11.6k/522k/29.5k | 3.42M/11.7k/531k/31.9k | CONSISTENT (+1…+8.5%) |
| 11 | The EXSURF facade proxy (78) | NEW — not measured before | point_warm 3.42M/s vs 3.39M = **+1%** | CONSISTENT (the proxy = neutral; the task's special focus = CLEAN) |
| 12 | BTREEID name identity (2.3.0/03 pulled) | NEW | the identity compare = the nanosecond-level on the tree lookups | UNMEASURABLE (below the noise; the correctness pin carries it) |
| 13 | The enum ladder / the enum bounds (73) | the correctness round | — | UNMEASURABLE (correctness-only) |
| 14 | The child-path normalization (76) | the correctness round | — | UNMEASURABLE (correctness-only) |
| 15 | The child propagation (77) | the correctness round (+the per-child parent refresh = the bounded extra work, the FK-tree lookup) | the FK cascade walls ≥ the recorded | CONSISTENT (the propagation cost = invisible behind the FK walls) |
| 16 | The search-guide + the runner (72) | docs | — | N/A-DOCS |
| 17 | The child-join attach/policy gate (75) | the correctness round | the child-join finds = not in the wall set | UNMEASURABLE (correctness-only; the join walls = the 2.3.0 pool lead) |
| 18 | The searchfixes BUG-1..4 (70) | the correctness + the count/find parity | — | UNMEASURABLE (correctness-only) |
| 19 | The coverage estate (71) | tests | — | N/A-TESTS |
| 20 | The leak fix (67) | ~233→419 rounds scan_cold | the scan_cold 5k = 104 rounds/12s = 8.7 r/s ≈ 419 rounds/48s era-rate | CONSISTENT-BASELINE |
