# The FK OFF fresh cells (2026-12/06, the same protocol as the FK ON pass)

The gap-close run: fkEnabled=**false** (the rest identical — atomicCommits=false,
1 fork, -wi 2 -w 2s -i 3 -r 5s, -Xmx2g, n/a loadavg 2.29 at the start). The raw:
fk-off-220.json (this dir + bench-220-h2h-2026-12/).

| benchmark | children | parents | fk OFF (2.2.0 fresh) ops/s | fk ON (2.2.0 fresh) ops/s | the FK cost (OFF/ON) |
|---|---|---|---|---|---|
| cascadeSave | 1 | 1000 | 9,842.2 | 328.5 | **×30.0** |
| cascadeSave | 1 | 10000 | 9,678.1 | 321.1 | **×30.1** |
| cascadeSave | 10 | 1000 | 2,607.3 | 263.1 | **×9.9** |
| cascadeSave | 10 | 10000 | 2,389.4 | 237.9 | **×10.0** |
| childDelete | 1 | 1000 | 8,010.0 | 393.1 | **×20.4** |
| childDelete | 1 | 10000 | 7,966.4 | 268.4 | **×29.7** |
| childDelete | 10 | 1000 | 6,199.7 | 283.8 | **×21.8** |
| childDelete | 10 | 10000 | 6,062.9 | 250.8 | **×24.2** |
| parentUpdate | 1 | 1000 | 22,882.3 | 16,503.8 | ×1.4 |
| parentUpdate | 1 | 10000 | 23,058.5 | 15,226.2 | ×1.5 |
| parentUpdate | 10 | 1000 | 15,659.5 | 12,250.0 | ×1.3 |
| parentUpdate | 10 | 10000 | 16,833.7 | 11,515.1 | ×1.5 |

## The reading (vs the 2.1.x-era claims in BENCHMARKS-HISTORY)

- The parentUpdate band **×1.3–1.5** = the 2.1.x-era claim (1.25–1.35×, "inside the
  ≤2× band") confirmed and slightly grown.
- The cascade/childDelete costs = ×10–30 — LARGER than the 2.1.x-era degradation
  factors (×19.7–24.2 for the FK-OFF-vs-ON ratio on the same shapes was ~×20 for
  the cascade; the fresh c1 cells grew to ×30). The HONEST framing: the fk-off
  writes themselves grew ×1.8 (the engine journal/append fixes helped the no-FK
  path too — 5.4k→9.8k), while the fk-on writes grew ×1.3 — **the FK maintenance
  did not receive the same class of speedups the plain path received**, so the
  RELATIVE price of FK-on-write grew. The absolute fk-on throughput still improved
  vs 2.1.5 (×1.3) — the guidance stays "FK for integrity-critical graphs, not hot
  write loops", now with the fresh factor numbers.
- The parentUpdate cells = the cheap path (the no-children diff) — the factor
  ×1.3–1.5 = inside the ≤2× band ✓.
