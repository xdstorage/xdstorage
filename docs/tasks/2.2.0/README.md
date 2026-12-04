# 2.2.0 train — road maps: discovery (2026-10-26) + the external-evaluation intake (2026-11-23)

Compiled from the maintainer's discovery directions. One markdown file = one GitHub issue
(`scripts/sync-issues.sh` scans every `docs/tasks/<version>/` directory; the milestone =
the directory name). Frontmatter carries `title` / `labels` / `status` — the same contract
as the 2.1.0 train.

## Road Map A — engine core: Memory, Consistency, Durability

| # | File | Task | Labels | Est. |
|---|---|---|---|---|
| 01 | [consistency-core-standard-primitives](01-consistency-core-standard-primitives.md) | CORE CLOSED (2026-11-29, lane-A): STEP 1 landed (the Condition-backed waiting — the poll loops gone, the state machine 1:1); STEP 2 (the RRWL/StampedLock swap) REJECTED-WITH-EVIDENCE — the 26 probe showed every park sub-ms at t=10..100 and the throughput scaling 5.2x, the pain the migration targeted is gone | P0, engine, refactor | done |
| 02 | [loud-failures-no-quiet-self-heals](02-loud-failures-no-quiet-self-heals.md) | the silent-recovery inventory re-based on HEAD: 10 already-loud / 11 keep+warn / 1 keep+count (SEARCH_NULL_SKIPS) / 1 bug-fix — the graph fill refuses loudly (the quiet half-filled read banned, pinned) | P0, engine, tech-debt | done |
| 03 | [property-based-tests](03-property-based-tests.md) | jqwik property tests over the engine invariants | P1, testing | 2–3 sess |
| 05 | [w4d-memory-train](w4d-memory-train.md) | W-4d CLOSED (2026-12-01, lane-A steps 1-3 + the n50k PR 61c5315): the LRU skeleton + the disk-anchored reload (the reloadInProgress guard — the property-found re-trim defect) + the retention contract, behind cacheRecordsCap (the probe decided: the default stays 0 — the heap pressure at the canonical sizes does not justify the reload cost; the flag ships for the data-heavy consumers) | P0, engine, performance | done |
| 06 | [journal-wal-txid](journal-wal-txid.md → 06-journal-wal-txid.md) | transaction id + serial at the journal EOF (WAL hardening) | P1, engine, durability | 1 sess |
| 07 | [indexes-subdirectory](07-indexes-subdirectory.md) | indexes/ subdirectory layout + one-time migration | P2, engine, chore | 1–2 sess |
| 10 | [ci-stress-gate-policy](10-ci-stress-gate-policy.md) | CI green + the stress-in-gate/nightly policy decision | P1, ci | 0.5–1 sess |
| 12 | [nested-transactions-load-safety](12-nested-transactions-load-safety.md) | nested transactions: the sweep gap closed (2026-11-27, 2eb8be8); the DECISION (2026-12-02): the API stays AS IS — NOT RECOMMENDED in the docs, no deprecation, no lift | P2, engine, bug | done |
| 13 | [facade-load-investigation](13-facade-load-investigation.md) | the facade load test: failure causes + the performance improvement plan | P1, engine, performance | 2–3 sess — 2026-12/04 INVESTIGATION LANDED: the facade GREEN x3 isolated (the families fixed per FLAKY), the exclusion premise STALE (re-included 2026-11-21); the prioritized plan x4 (the facade-shape driver 0.5s, the FK scans 1-2s, the B3 striping 2-3s, the batch docs 0.5s) |
| 14 | [profiling-bottlenecks](14-profiling-bottlenecks.md) | engine-wide profiling → the bottleneck ledger (the evidence pack for 01/05/33) | P1, engine, performance | 2 sess |
| 21 | [fk-write-path](21-fk-write-path.md) | the FK O(relations) write-path scan → point lookups (the FKBENCH 23–160× verdict must land in a stated band) | P1, engine, performance, w4-design | 2–3 sess — 2026-12/04 THE CONSTANT ATTRIBUTED: the fk_on CPU 63.8% = LinkedList.node(int) — the O(N^2) position scans over the t=500 FK trees; NOT a disk floor; the fix attempt reverted (the duplicate-ordering + latch-leak shapes); the full-correct fix = the design round (the parity net first, 1-2 sess) |
| 22 | [lazy-read-snapshot](22-lazy-read-snapshot.md) | READSNAP DONE (2026-12/03): the probe GO (scan_cold 50k +10.8%) → **the investigation proved the snapshot VESTIGIAL** (the per-tx wrapper clones; the foreign serving = prevObject; the rollback heals by the staged-clone discard) → the implementation = **the eager clone REMOVED** (ba7534e), NOT the codegen hooks; **THE BYPRODUCTS: the rollback content-restore was INERT (the fillObject args reversed — fixed 66bca64) + the serving-contract pins**; scan_cold +7% (5k) / +3..11% (50k); the WRAPLAYER "10–33% by graph size" corrected (the plain clone is shallow) | P2, engine, performance, codegen | done |
| 23 | [r56-multiscan-race](23-r56-multiscan-race.md) | the multi-scan walk race (intermittent wrong EMPTY reads under concurrent writes): the deterministic repro + the version-validated retry (the latch-held experiment is rejected with evidence) | P1, engine, bug, testing | 2–3 sess |
| 24 | [journal-append-syscalls](24-journal-append-syscalls.md) | JOURNALAPPEND DONE (2026-12/03, the perf pair): the append-state cache + mkdirs-once + the lock identity canonicalized once per path (the realpath-per-append was the hidden multiplier inside the ledger's lxstat share); the loud-refusal contract for the externally-deleted journal (the no-create open) pinned; the caches reset per storage open (the gate catch: the multithreads class) — write_heavy ops +59.2%, CPU/op −43%, the metadata leaves 30.7% → 0.8% | P2, engine, performance | done |
| 25 | [parse-allocation-reduction](25-parse-allocation-reduction.md) | PARSEALLOC DONE (2026-12/03, the perf pair): the unquote's per-scalar Pattern.compile → the literal replace, the tokenizer's trim chain rebuilt on index bounds, the trailer split/matches hand-rolled — the format byte-identical, the golden pins green; scan_cold rounds +61% (246 → 397), the regex leaves 284 → 0, trim 140 → 0; the remaining cold load is GC-dominated (the FP-9 target) | P2, engine, performance | done |
| 26 | [contention-probe-scale](26-contention-probe-scale.md) | the PROFILE ledger cut (feeds task 01): the lock-wait distribution at t=25/50/100 — the park-vs-conflict table | P2, engine, performance | 0.5 d |
| 27 | [profiling-end-of-train](27-profiling-end-of-train.md) | the end-of-train matrix re-run vs the 2026-11-23 ledger — the before/after gate for every landed 2.2.0 optimization claim (the task-43 attribution method) | P1, engine, performance | 1 sess |
| 28 | [fk-cascade-fresh-instance](28-fk-cascade-fresh-instance.md) | the PROPTEST finding #7: on a fresh instance the FK cascade commit reports success but load(parent) NULLs, the FK tree NPEs next — triage (engine vs harness), the fix rides both lines | P1, engine, bug | 1 sess + fix |
| 29 | [explain-tx-contract](29-explain-tx-contract.md) | the PROPTEST finding #5: explain() is the only tx-bound method that works without a transaction — the ruling + the alignment + the pin | P2, engine, docs | 0.5 sess |
| 30 | [property-lifecycle-discipline](30-property-lifecycle-discipline.md) | the PROPTEST finding #8: the property-harness reopen/re-registration pattern codified; the id never-reissue pin un-reds | P3, testing | 0.5 sess |
| 31 | [visibility-budget-redesign](31-visibility-budget-redesign.md) | the infra-visibility wait: poll-and-deadline → commit-notification (the incident: the cold-first-tx codegen exceeded the 3 s cap → serving absent; the interim = the timeout default raised to 15 s) | P2, engine, design | 1–2 sess — VISBUDGET DONE (2026-12/04): the wait = the commit-notification (the record-monitor parking; the notifyAll on the publish/the rollback), the 50 ms slice = the owner-crash fallback, the budget = visibilityWaitBudgetMs (0 = tx timeout); the poll-spin gone; pins x2; suite 1899/0 |
| 32 | [dupkeys-concurrent-delete-miss](32-dupkeys-concurrent-delete-miss.md) | the concurrent targeted delete threw "does not exists" for a verified-existing pair — the sound retry predicate + the leaf-chain walk (the duplicate SPAN mechanism, no concurrency needed); the CI ×3 watch stays open | P1, engine, bug | 1 sess |
| 33 | [leaf-overflow-duplicates](33-leaf-overflow-duplicates.md) | the duplicate-range terminal leaves grew unbounded (the chain branch mutated nextLeaf, no split check) — the split fires on the mutated leaf + the R-54 deadline budget ported to inserts; the «переполнение ноды» invariants un-disabled | P2, engine, bug | 0.5 sess |
| 50 | [commit-marker-cross-resource-atomicity](50-commit-marker-cross-resource-atomicity.md) | COMMITMARK DONE (2026-12/03, closed by the maintainer): the commit journal = the durable point of no return; the flag FLIPPED ON (41b61f8); the soak caught 3 real defects (D1 the stale set, D2 the absent-journal semantics, D3 the inventories) then settled — 2 flipped nightlies VERIFIED GREEN (#242, #270) + every merged-main push CI green (1888 each); the marker measurably free (the worst arm −2.2%); the characterization turned around (every seam → all-or-nothing) | P0, engine, durability | done |
| 51 | [shutdown-checkpoint-commit-race](51-shutdown-checkpoint-commit-race.md) | SHUTCKPT: the shutdown checkpoint cut a commit between its phases — a commit that returned success was lost at the next open; `shutdown()` returned under a write; `transaction.commit()` was not refused after the shutdown (found by the Windows leg, run 3) | P0, engine, durability, bug | 1 sess |
| 52 | [52-portrel-storage-relative-paths](52-portrel-storage-relative-paths.md) | PORTREL DONE (2026-12-02, the same-day design word): the recorded ids are STORAGE-RELATIVE tails + the one-time absolute anchor + the tail-cut re-anchor (lazy migration; relocate kept for legacy); the pins red-before 4 red → green (the cp -r redirect, the CWD move, the parent rename, the backupTo keeper); THE DE-VACUUM FIND: the torn-base+intact-journal recovery never existed (the matrix cell passed through the redirect) — fixed; verify() gained the RECORDED PREFIX warning + the REDIRECT SHAPE finding; EMBEDDING's copy story flipped (cp -r stands on its own) | P2, engine, storage | done |
| 53 | [53-canonical-yaml-indent](53-canonical-yaml-indent.md) | CANYAML DONE (2026-12/03): the writer emits the canonical space indent (2/level) + LF; the tolerant tokenizer reads TAB and SPACE per-file, the mixed refuses loudly; the containers moved under items:/entries: (the deviation the filing missed — invalid YAML even without the tabs); verify() names the unmigrated (TAB-INDENTED FILE); the standard-parser acceptance (python-yaml) green in the suite; the cold-load cost −10..12% disclosed (the readability price; the task-25 wins intact) | P2, engine, serialization | done |
| 54 | [license-notice-headers](54-license-notice-headers.md) | LICNOTICE (P3): the NOTICE file + the Apache-2.0 headers on every src file (the sweep-then-gate order per task 34) + the generated-wrappers attribution line + the contribution note | P3, chore, docs | 0.5 sess |
| 55 | [55-index-resource-recovery](55-index-resource-recovery.md) | IDXREC DONE (2026-12/04, the maintainer's word): the torn id-index base with nothing to replay REBUILDS from the data fragments (the fragments read through the engine's own machinery; the destroyed data = the loud refusal, cause-chained; the rebuilt entries journal = DURABLE); the empty class = the healthy empty index (the old contract refused that cell wrongly); pins ×5 (red-before: the loud refusal); the FLAKY W1 row closed; **the search trees = the follow-up → task 62** | P2, engine, durability | done |
| 56 | [toolscli-consolidation](56-toolscli-consolidation.md) | TOOLSCLI DONE (2026-12/03): the contract table (9 subcommands, 0/1/2/3) pinned first; schema-diff/migrate/compact moved to the tools module (the native/mapped exits); generate-wrappers STAYS in the main jar (the JRE flow scope amendment); the main jar grep-proof 0 mains; the shaded jar end-to-end (the --help 9-command catalog, verify=1 on the damaged fill); EMBEDDING § Tooling rewritten to the one-entry story | P2, platform, chore | done |
| 57 | [agent-lifecycle-it](57-agent-lifecycle-it.md) | AGELIFE DONE (2026-12/04): the script green small+large (18 asserts, strict after the fixes); THREE engine findings found AND fixed same-day (the trust named-closure, the verify empty-journal false positive, the FK parent-reference collection bug — the codegen story corrected); EMBEDDING's adoption walkthrough; the traps ledger (the stale shade, the classless jar, the pipes) | P2, testing, docs | done |
| 58 | [agents-guide](58-agents-guide.md) | AGENTSGUIDE (P2): the AI-agent guide for the technical writer — the prepared structure: the adoption walkthrough, the 9-subcommand catalog with the exit/--json contract, reading the JSON (the honest live-counts limitation), the trust model, the concurrency story, the recovery recipes; + the README quickstart drift fix (the nonexistent FilesFormat overload) | P2, docs | 1 sess |
| 59 | [multi-agent-concurrency](59-multi-agent-concurrency.md) | MULTIAGENT (P2): the multi-agent concurrency — VERIFIED working (the lock-free parallel inspectors on a live folder, the honest IN USE, the second-writer refusal with the holder pid); FIX the lying live-counts (records: 0 while the journal holds the commits) + the N-agent recipe + the automated writer/inspectors scenario. The multi-writer stays out (09/20) | P2, engine, docs | 1 sess |
| 60 | [agent-lifecycle-pr-ci](60-agent-lifecycle-pr-ci.md) | AGELIFECI (P2): the task-57 lifecycle script wired into the PR pipeline as its own job (the deliberate-break proof once, the artifacts on the failure); the Windows twin = the follow-up | P2, testing, ci | 0.5 sess |
| 61 | [trustbdy-followups](61-trustbdy-followups.md) | TRUSTBDY2 DONE (2026-12/04): the containers gated (all five YAML sites; the canary constructor delta = 0 — red-before: the load served), the anchor hardened (the claim tier corroborates against the closure marker ONLY — the metadata introspection is not evidence: the combined-run regression proved claim+introspection defeats the gate), the subtype surface (`trustedClasses` config), the JDK containers by TYPE (SingletonList both formats); the fill depth guard (the alien record refuses, the null-key NPE killed); the two-walk coexistence recorded; pins ×4 red-before | P1, engine, security | done |
| 62 | [search-tree-rebuild](62-search-tree-rebuild.md) | SEARCHREBUILD (P2, durability): the IDXREC-55 generalization to the SEARCH indexes — the B+tree pair on a torn base refuses loudly today (the trees are derivable from the data); the rebuild = the 55 walk + the field extraction + the public-insert re-entry; the pair rule (no half-pair serving); the five-typed upgrade limitation decided here | P2, engine, durability | 1–2 sess — 2026-12/04 THE DESIGN-ROUND VERDICT: DEFER to 2.3.0 RECOMMENDED (the torn search tree = the rare artificial-copy state; the loud refusal honest with the loads serving; the internal-tx probe = the 2.3.0 entry point) — THE CHOICE = THE MAINTAINER’S |
| 63 | [utf8-cold-decode](63-utf8-cold-decode.md) | UTF8COLD (P2): the UTF-8 decode = the dominant scan_cold leaf — 2026-12/04 round-1 DONE-NEGATIVE (the bulk-decode A/B = NO WIN); **2026-12/05 round-2 DONE-POSITIVE: the ASCII fast-path decode (no byte ≥ 0x80 ⇒ the ISO-8859-1 bulk-copy) in ALL 13 read chains — +7.4%/+5% scan_cold; the equivalence pinned (the 500-seed fuzz + the round-trips); ALSO FOUND IOTLLEAK-67 (the leak capped the round-1 arms — the round-1 A/B numbers invalid)** | P2, engine, performance | done-positive |
| 64 | [write-serialization-attribution](64-write-serialization-attribution.md) | WRITEATTR DONE (2026-12/04): the write-side sub-leaf table landed (the stack-level decomposition of 1310 samples: the AQS 17.5% = the out-of-scope structural, the emitter indent 11.2%, the block objects 8.3%, the scalar single-quote 6.1%...); the INDENT CACHE landed (+58% on the scan-bound shape: 111.4→176.3 ops/s); the escape fast-path = within noise (the correct pattern); the yaml golden fixtures 375/0 byte-stable | P2, engine, performance | done |
| 65 | [findphysical-coldopen-lock](65-findphysical-coldopen-lock.md) | COLDLOCK DONE (2026-12/04): the design note recorded — the tree-level write lock = the DESIGNED guard for the two-field atomic header refresh + the JMM visibility (the fields are NOT volatile); the narrowing = the preserved lead (the volatile root/firstLeaf through ~30 sites + the benign-race analysis = the future design item, not a patch); the Windows red = the test's 100ms budget meeting the real contention | P2, engine, performance | done |
| 66 | [nodesnap-snapshot-race](66-nodesnap-snapshot-race.md) | NODESNAP DONE (2026-12/05): the commit-phase snapshot race — the leafscan's raw-iterator `keyIt.add` + the split/delete `iterator.remove()`s mutate the node lists WITHOUT the R-43 list monitor, and the MVCC cloner walked unmonitored since inception (AIOOBE + the SILENT null-tail torn node files); the monitor at ALL 14 iterator sites + the cloner; pins ×3 red-before (96 AIOOBE) → green; storm 1/12 → 0/12; LESSONS: the iterator ops on synchronizedList = the RAW mutations; the pin must drive the DEFECT's path (the descending payloads — the ascending inserts hide the defect) | P1, engine, concurrency | done |
| 67 | [io-codec-threadlocal-leak](67-io-codec-threadlocal-leak.md) | IOTLLEAK DONE (2026-12/05): the IO factories' instance-ThreadLocal codec cache = the value→services→factory→key cycle = the ETERNAL ThreadLocalMap entries — every storage graph leaked into every writing thread (~9.2 MB per open→load→shutdown cycle at 5k); the fix = the fresh codecs per call (the stateless shells); the residual 13.5 KB/cycle = the noise; **THE LEAK WAS THE SCAN_COLD CEILING (233→419 rounds at 5k) — the task-27 LEDGER shares are leak-inflated → task 68; the class generalized → task 69** | P1, engine, memory | done |
| 68 | [postleak-rereprofile](68-postleak-rereprofile.md) | RELEDGER (P2): the profiles re-measured on the leak-free tree — the endoftrain LEDGER shares are leak-era (67) and the tree since gained the fast-path (63r2) + the indent cache (64); the fresh digest set (the 27-harness scenarios × 5k/50k) + the LEDGER with the per-shift attribution to the three named causes; the next-dominant list per shape (reducible / structural / intrinsic) = the 2.3.0 pool feed + the FP-9 baseline refresh | P2, engine, performance | 0.5–1 sess |
| 69 | [threadlocal-retention-audit](69-threadlocal-retention-audit.md) | TLAUDIT (P2): the IOTLLEAK-class audit — every ThreadLocal / static-mutable field / long-lived cache in src/main through the 67 cycle test (does the cached value strongly reach the cache's owner = the eternal entry); the inventory table with the file:line verdicts; the 67-class findings fixed same-session (red-before pins), the design-class filed; the 67 residual re-confirm (the leak_probe) | P2, engine, memory | 0.5–1 sess |

Gates: the design rounds before 01/05 (the house rule); property tests grow as the core
changes (03 protects 01); nightly ×3 green is the train's continuous gate.

## Road Map B — platform: JRE and server

| # | File | Task | Labels | Est. |
|---|---|---|---|---|
| 08 | [fp3-jre-aot](08-fp3-jre-aot.md) | FP-3 pulled forward: AOT wrapper generation — run on a JRE | P0, engine, feature | 3–4 sess |
| 09 | [server-mode-feasibility](09-server-mode-feasibility.md) | server mode feasibility/design + the positioning decision (design ONLY; implementation is a 3.0 candidate) | P2, engine, feature | 1 sess |
| 15 | [backup-api](15-backup-api.md) | backupTo(Path) + restore contract — FP-5's backup core pulled forward (PRODUCT_REVIEW non-negotiable) | P0, engine, feature | 2–3 sess |
| 16 | [tools-cli](16-tools-cli.md) | TOOLS DONE (2026-12/03): tools/xdstorage-tools (the standalone module — the System.out/err ban keeps the CLI out of the library jar): verify/inspect/export-json/backup/recipe, --json, the exit codes 0/1/2 (verified live); migrate + the shaded jar = the documented follow-ups | P1, engine, feature | done |
| 17 | [migration-schema-diff](17-migration-schema-diff.md) | schema diff + the migration command (PRODUCT_REVIEW #3/#5) | P2, engine, feature | 1–2 sess |
| 18 | [agent-integration-surface](18-agent-integration-surface.md) | AGENT DONE (2026-12/03): the layout (a) — the facade package io.github.xdstorage.agent (inspect/recipe/toJson/fromJson) + tools/xdstorage-tools CLI; the read-only contract (no locks/writes, the files-untouched pin), the dependency-free JSON (the golden shape pinned); the core interfaces untouched | P2, engine, docs, feature | done |
| 19 | [recovery-recipe-automation](19-recovery-recipe-automation.md) | RECAUTO DONE (2026-12/03, the scope cut): recipe <folder> — every verify finding family → the concrete steps (the backup-first step); the CLI subcommand; the --execute automation = the follow-up | P2, engine, feature | done |

## External-evaluation intake (2026-11-23 — tasks 34–49)

Compiled from the external evaluation of 2026-11-23 (a static third-party review of
commit `49f54be`). EVERY finding was re-verified against main @ `fec923d` before
filing — several were already fixed (the disabled B+tree invariants → task 33; the FK
chain-scan → task 21) or covered (the commit atomicity → task 06 amended; the polling
locks → task 01 confirmed; the JDK/CWD coupling → task 08 confirmed). The evaluation
document itself stays OUT of the repo: its §5 analyzes the developer personally
(weekend/timezone stats), which does not belong in a public archive.

| # | File | Task | Labels | Est. |
|---|---|---|---|---|
| 34 | [checkstyle-build-gate](34-checkstyle-build-gate.md) | Checkstyle: the gate ENFORCES (the phase-2b flip + the half-flip completion d1456f6 — the Checker severity had stayed warning, the probe caught the no-op; 31 blind-window violations swept); phase-2a the exec sweep 177 files done; PMD/SpotBugs = the recorded candidates (+ the exec-bit sweep: 177 files 100755→100644; the fail-fast flip PREPARED on the lane-B branch — the main merge awaits the maintainer's word; PMD/SpotBugs = the recorded candidates) | P2, build, tech-debt | phase 2a done; 2b (the flip) pending the word |
| 35 | [lazy-getter-collection-check](35-lazy-getter-collection-check.md) | WRAPGEN: the lazy-getter codegen asks the type question backwards — List/Set/Map-typed lazy fields load as single objects (silent wrong reads) | P1, engine, bug, codegen | 1 sess + fix |
| 36 | [xml-reader-xxe-hardening](36-xml-reader-xxe-hardening.md) | XXE: the four StAX sites parse DTDs/external entities bare — harden + the loud pin (CWE-611; the 2.1.4 hotfix candidate) | P1, security, bug | 0.5–1 sess |
| 37 | [data-folder-trust-boundary](37-data-folder-trust-boundary.md) | TRUSTBDY DONE (2026-12/03): the entity-resolution trust gate (18 sites) — the opened folder's declared classes only, the loud named refusal, the allowForeignClasses opt-out; the pins red-before (the foreign class instantiated silently before); the estate 36/0f/0e; 2026-12/03 (the review): the reopen defect fixed — the embedded types join the trust set, the refusal unmasked; four findings left open in the file | P2, security, design | done |
| 38 | [find-readlock-leak](38-find-readlock-leak.md) | LKLEAK: the R-35 open hole audited — COVERED at HEAD (the stale comment); the release-on-unwind delta guard landed at the three tree entries + the pins ×4 | P1, engine, bug | done |
| 39 | [multi-index-point-search](39-multi-index-point-search.md) | IDXPT: the 2026-12-02 re-measure splits the premise — the POINT search is fixed by FKWRITE (351k ops/s at N50k, the keyed descent); the RANGE positioning still scans from firstLeaf — the remaining scope | P2, engine, performance | re-measured; the range scope open — 2026-12/04 RANGE ROUND REVERTED: the premise REFUTED by measurement (the firstLeaf walk = the cheap key-comparison pass; the historical collapse = the result-size/hydration story); the descent implemented+correct+reverted (one NPE lead: the null-objectId search-key toString); the range real price = the HYDRATION (the re-scoped task); the positioning = the scaling insurance (the design round decides) | — 2026-12/04 RE-SCOPE DONE: B the NPE lead RESOLVED (the seek template toString null-guard, the mixed-type pins x3), A the hydration probe done-negative (the per-object layout unbatchable, FP-9 the lever), C the positioning DEFER recommended; the range real price = the HYDRATION (the cold 195us/record, the warm 5.4us)
| 40 | [yaml-string-newline-null](40-yaml-string-newline-null.md) | YAMLSTR: the newline-in-string corrupts the record (only `'` escaped) + the literal "null" reads back as null — silent corruption; PropModel un-avoidance | P1, engine, bug | 1–2 sess |
| 41 | [simple-types-uuid-java-time](41-simple-types-uuid-java-time.md) | SIMPLETYPES: UUID + java.time are not simple types (persist as child references, degrade) — the built-ins + the extension-surface answer | P2, engine, feature | 1–2 sess |
| 42 | [audit-claims-triage](42-audit-claims-triage.md) | AUDCLAIMS triaged on the current tree: claim 1 (the XML end marker) DISPROVEN — the loud parse failure; claim 2 (the short-class-name collisions) CONFIRMED + pinned (the layout spin); claim 3 (the never-evicting caches) confirmed mechanically (the posture non-issue; the limitation spin) | P2, engine, testing | done |
| 43 | [verify-report-api](43-verify-report-api.md) | VERIFYAPI resolved: the structured verify report already existed — the 7 [VERIFY] debug System.err prints in the library walk converted to slf4j DEBUG; the CLI prints kept | P2, engine, tech-debt | done |
| 44 | [deprecated-newinstance-sweep](44-deprecated-newinstance-sweep.md) | REFLECT done: the deprecated Class.newInstance() swept — 30 sites to getDeclaredConstructor().newInstance() (the per-catch-site audit; grep-proof 0 left) | P3, engine, tech-debt | done |
| 45 | [docs-factual-drift](45-docs-factual-drift.md) | DOCSDRIFT done: the three drifts resolved — the fsync ~95× canonical (the ~8× named the stale 2.0-era shape), the lock javadoc 100 ms (the 5 s intent question recorded), the GUIDE 3 s remnants cleaned | P2, docs, tech-debt | done |
| 46 | [degradation-paths-audit](46-degradation-paths-audit.md) | DEGPATHS: catch(Throwable) ×69 / catch(Exception) ×235 / Thread.sleep ×8 — the per-site DELIBERATE/SWALLOW/BUG ledger (read-only; the fixes spin) | P3, engine, tech-debt | 1–2 sess |
| 47 | [ci-red-rate-triage](47-ci-red-rate-triage.md) | CISTAB: pushes 17/66 red, nightlies 8/11, releases 4/8 — the failure-family census and elimination (the task-10 policy input; the re-census <5%) | P1, ci, tech-debt | 1–2 sess + watch |
| 48 | [48-search-index-journal-durability](48-search-index-journal-durability.md) | SRCHJNL DONE (2026-12/03): the verification (the unbuffered write: the kill keeps, the power loss loses the whole-life tail) → the matrix → variant (a) landed: the journal honors durableWrites (the flush+fsync on the durable path; ≈5.5 ms/append on the opt-in shape); **THE LATENT DEFECT: the sentinel token was isSentinel=false — the replay returned 0 BY CONSTRUCTION — fixed**; the kill pin + the sync pin; EMBEDDING matrix row | P2, engine, durability | done |
| 49 | [process-posture](49-process-posture.md) | PROCESS: the commit subjects ≤72+body (the journal moves to the body); the direct-commit posture recorded; the self-authored review docs honestly labeled | P3, chore | 0.5 sess |

The evaluation-finding mapping (what went where):

- §3.3.1 the commit non-atomicity → task 06 (amended: the mid-file replay corruption
  is NOT a torn tail — loud per task 02 + the remainder counter; LANDED 2026-11-24) + the
  cross-resource hole itself → task 50 (PROVEN on real crash folders; the design round
  in docs/analysis/COMMIT_ATOMICITY_DESIGN.md).
- §3.3.2 durability off by default → stays a documented product decision; the search
  journal's never-flush → task 48.
- §3.3.3 the polling locks → task 01 (independent confirmation; the javadoc mismatch → 45).
- §3.3.4 the MULTI point-search chain scan → task 39.
- §3.3.5 the read-lock leak → task 38 (R-35, confirmed live).
- §3.3.6 the YAML dialect edges → task 40.
- §3.3.7 the serialization defects → already fixed 23.11 (2.1.2; the evaluation acknowledges).
- §3.3.8 UUID/java.time → task 41.
- §3.3.9 the trust boundary + XXE → tasks 36/37.
- §3.3.10 the JDK/CWD coupling → task 08 (confirmed + the CWD design constraint;
  LANDED 2026-11-27 — build-time wrappers through a standalone plugin module; the demo
  proven on a jlink image in a read-only sandbox, the container image itself not built).
- §3.3.11 the journal replay → task 06 (amended).
- §3.3.12 the inverted lazy-getter checks → task 35.
- §3.3.13 the stderr in verify() → task 43 (+ 34's ban unblocked).
- §3.3.14 the unverified claims → task 42.
- §3.4/§3.5 the code/test metrics → tasks 34/44/46 (the disabled invariants of §3.5 —
  already un-disabled by task 33, no task).
- §4.3 the process critiques → tasks 47/49 (the CI red rate; the convention/labeling).

## Train-level tasks

| # | File | Task | Labels | Est. |
|---|---|---|---|---|
Announcement input: [docs/announcements/2.2.0-ANNOUNCEMENT-NOTES.md](../../announcements/2.2.0-ANNOUNCEMENT-NOTES.md) (draft notes, 2026-11-22).

| 11 | [feature-announcement](11-feature-announcement.md) | the 2.2.0 feature announcement (landing + guide) | P1, docs | 0.5–1 d |

## Discovery mapping (what went where)

- Memory items → 05 (+ task 46 in 2.1.0 for the wrapper leak); "hold the data resource
  during transactions" is 05's retention contract.
- Consistency items → 01/02 (+ task 45 in 2.1.0 for the commit-refusal diagnosis).
- Durability: "journal for StoreAsClassObjects" is **already shipped** (W-1/W-3, 2.1.0) —
  the remaining WAL/tx-id hardening is 06.
- First-priority items 1–2 → tasks 45/46 in 2.1.0 (defect-class, in the current train);
  items 3/5 → 01; item 4 → 10 (+ tasks 35/36 in 2.1.0); item 6 → 02; item 7 → 03;
  item 8 → 04.
- "JRE not JDK" → Road Map B (FP-3 pulled forward per the maintainer's demand).
- "Server mode" → Road Map B as a DESIGN-ONLY task: it contradicts the recorded
  "no servers" positioning, so the go/no-go decision is explicit and first.
- Landing items → task 44 (2.1.0) scope: the AI-search angle, the git-friendly fixtures
  example, the why-not-SQLite pointer.
- The developer analysis documents (docs/analysis/ — the consistency and durability
  implementation plans, indexed in docs/analysis/README.md) are the step-by-step inputs
  for Road Map A tasks 01/02/06/05: P0-1/P0-2/P0-3 and P1-1/P1-2 map 1:1 to those train
  tasks; P2-1/P3-1/P3-2 are the follow-ups (tasks 19/20 in 2.1.0).
