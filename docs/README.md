# The documentation map

One question — one document. This page is the shelf map: which document answers
which question, in which order to read them. The frozen working documents of the
finished waves live in [history/](history/) with a FROZEN banner naming where
their results live — they are not maintained.

## Shelf 1 — start here

| Read | What it gives you |
|---|---|
| [README](../README.md) | what the storage is, the quick start, the «when not» |
| [GUIDE](GUIDE.md) | the full reference: the model, the transactions, the search, the triggers, the operability. The API details are the javadoc on `IXdStorage`/`IXdFileStorage`/`XdStorageProvider` — the release profile fails on any javadoc warning |
| [MODEL-GUIDE](MODEL-GUIDE.md) | the practitioner's companion to the data model: the contracts, the traps, the trap ledger, the model author's checklist, the FTS annotation contract (§9) |
| [EMBEDDING](EMBEDDING.md) | the operational contract: threads, statics, codegen, lifecycle, durability, the compatibility matrix, running on a JRE |
| [examples/quickstart](../examples/quickstart/README.md) | the asserted end-to-end lifecycle; `bash scripts/agent-lifecycle.sh` walks the whole adoption path (build → schema → write → wrappers → CLI) |

## Shelf 1b — performance & the honest limits

| Read | What it gives you |
|---|---|
| [PERFORMANCE](PERFORMANCE.md) | **the real measured numbers**: the write path (p50=12ms/max=45ms), the swarm (24 498 ops, 0 lost), the client latencies, the optimization deltas |
| [PERF-SWARM-REPORT](PERF-SWARM-REPORT-2026-12-26.md) | the full agent-swarm reference: the workload, the findings, the honest caveats, §8 = the post-optimization reference |
| [BENCHMARKS-HISTORY](BENCHMARKS-HISTORY.md) | the run ledger: every measured pass, every optimization delta, the lessons |
| [LIMITATIONS](LIMITATIONS.md) | **the constraints page**: every rule = RULE + WHY + DO — safe to feed to an agent verbatim (the blobs, the vectors, the sidecar, the throughput & the concurrency) |

## Shelf 1c — the contracts

| Read | What it gives you |
|---|---|
| [SNAPSHOT-CONTRACT](SNAPSHOT-CONTRACT.md) | the SNAPSHOT semantics: the version chains, the insert invisibility, the reader guarantees (the F1/F4 era) |
| [MCP_DOCUMENTATION](MCP_DOCUMENTATION.md) | the MCP surface: the tools, the transports (the streamable /mcp) |
| [MCP-TWO-BASES](MCP-TWO-BASES.md) | the two-bases shape: kb + apocalipsis, the same tool names, the separation |

## Shelf 2 — by task

| I want to… | read | more |
|---|---|---|
| define a data model without stepping on the traps | [MODEL-GUIDE](MODEL-GUIDE.md) | [EXPERIENCE-MODEL](EXPERIENCE-MODEL.md) |
| search, index and order properly | [SEARCH-GUIDE](SEARCH-GUIDE.md) | the guide's examples are cited from the suite |
| write an application on it, fast | [EXPERIENCE-APPS](EXPERIENCE-APPS.md) | the [app-developer skill](../.agents/skills/xdstorage-app-developer/SKILL.md) |
| read the raw folder, repair with the hands | [EXPERIENCE-DIRECT](EXPERIENCE-DIRECT.md) | — |
| operate a folder: inspect, back up, recover | [SHELL-GUIDE](SHELL-GUIDE.md) | [EXPERIENCE-TOOLS](EXPERIENCE-TOOLS.md) |
| give AI agents a shared memory | [AGENT-ACCESS-GUIDE](AGENT-ACCESS-GUIDE.md) | [MCP_DOCUMENTATION](MCP_DOCUMENTATION.md) |
| create a new base with the declarative contract | [BASE-CREATION-GUIDE](BASE-CREATION-GUIDE.md) | the purpose ask, the state model, the collab protocol |
| drive it as an AI agent | [AGENTS-GUIDE](AGENTS-GUIDE.md) | — |
| run two agents as a working pair on it | [AGENT-PAIRING-ARTICLE](announcements/AGENT-PAIRING-ARTICLE.md) | the repo-fact story: the two streams, the plan-as-contract, the red-before, the closure discipline |
| know whether it is fast enough for me | [DECISION-GUIDE](DECISION-GUIDE.md) | the numbers: [BENCHMARKS](BENCHMARKS.md) |
| deploy and operate for a team | [DEPLOYMENT](DEPLOYMENT.md) | — |
| see a worked application | [examples/task-manager](../examples/task-manager/README.md) | [task-board](../examples/task-board/README.md) · [solar-system](../examples/solar-system) |
| know what changed and what broke | [CHANGELOG](../CHANGELOG.md) | — |
| follow the trains (the tasks, the statuses) | [2.4.0](tasks/2.4.0/README.md) · [2.3.0](tasks/2.3.0/README.md) · [2.2.0](tasks/2.2.0/README.md) · [2.1.0](tasks/2.1.0/README.md) | the ✅/🔲 boards |

The practitioner's accounts behind shelf 2 (the real applications: the task
manager, the task board, the solar-system universe — 560 records, 13 classes,
the two- and five-level FK chains): the **EXPERIENCE quartet** —
[EXPERIENCE-MODEL](EXPERIENCE-MODEL.md) (the annotation-pair relations, the
silent traps, the change ritual), [EXPERIENCE-APPS](EXPERIENCE-APPS.md) (the
service pattern, the transaction/thread rules, the bulk seeding),
[EXPERIENCE-DIRECT](EXPERIENCE-DIRECT.md) (the folder itself, the safe raw
reads, the failure drills), [EXPERIENCE-TOOLS](EXPERIENCE-TOOLS.md) (inspect as
the truth anchor, the exit contract, the 2.3.0 additions).
[ROLE-RECIPES](ROLE-RECIPES.md) compiles the working patterns per role.

## Shelf 3 — the maintainer

| Read | What it gives you |
|---|---|
| [MASTER-PLAN](MASTER-PLAN.md) | the live roadmap and the tracks |
| [OPERATIONS](OPERATIONS.md) | the senior-java estate runbook: the start/stop/upgrade, the failure playbook (the lock, the relay, the FTS zero, the divergence), the hard rules — every procedure verified on the live estate |
| [OBSERVABILITY](OBSERVABILITY.md) | the metrics/logs/alerts subpage: `/metrics` fields, the ops log + the relay counter, the watchdog alert conditions + the drill recipes |
| [docs/tasks/](tasks) | the per-task filings of the trains (2.4.0 = the current) |
| [BENCHMARKS](BENCHMARKS.md) | the current measured state — every performance number's home |
| [BENCHMARKS-HISTORY](BENCHMARKS-HISTORY.md) | the historical baselines (labeled, never the current source) |
| [history/](history/) | the frozen programs: the write-path designs, the optimization waves, [FLAKY](history/FLAKY.md), [RELEASE-PLAN](history/RELEASE-PLAN.md), [PERFORMANCE-RECOMMENDATIONS](history/PERFORMANCE-RECOMMENDATIONS.md) |
| the task board | the GitHub issues, synced from docs/tasks/ |
| `.agents/skills/` | the working skills (the architect analysis, the DBMS engine, the tech writer, the profiler, the app developer) |
