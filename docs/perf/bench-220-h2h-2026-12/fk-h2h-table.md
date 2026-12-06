# The FK A/B head-to-head (the fresh pair, the same instrument: JMH 1 fork, fkEnabled=true, atomicCommits=false)

| benchmark | children | parents | v2.1.5 | 2.2.0 | delta |
|---|---|---|---|---|---|
| cascadeSave | 1 | 1000 | 246.2 | 328.5 | ×1.33 |
| cascadeSave | 1 | 10000 | 239.0 | 321.1 | ×1.34 |
| cascadeSave | 10 | 1000 | 106.3 | 263.1 | **×2.48** |
| cascadeSave | 10 | 10000 | 106.1 | 237.9 | **×2.24** |
| childDelete | 1 | 1000 | 332.5 | 393.1 | ×1.18 |
| childDelete | 1 | 10000 | 213.1 | 268.4 | ×1.26 |
| childDelete | 10 | 1000 | 218.2 | 283.8 | ×1.30 |
| childDelete | 10 | 10000 | 207.2 | 250.8 | ×1.21 |
| parentUpdate | 1 | 1000 | 11,890.8 | 16,503.8 | ×1.39 |
| parentUpdate | 1 | 10000 | 11,152.8 | 15,226.2 | ×1.37 |
| parentUpdate | 10 | 1000 | 9,497.7 | 12,250.0 | ×1.29 |
| parentUpdate | 10 | 10000 | 9,390.1 | 11,515.1 | ×1.23 |

All 12 cells ≥ ×1.18. The 10-children cascade = ×2.2–2.5 (the keyed descent + the
leafscan position-scan kill + the propagation fixes on top).
