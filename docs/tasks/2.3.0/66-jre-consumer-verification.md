---
title: "[2.3.0][JREDOCS] The consumer JRE story — verify the documented plugin flow on the 2.3.0 tree and write the guarantee down explicitly (DEPLOYMENT for the evaluating teams)"
labels: [2.3.0-train, docs, release-prep, verification]
priority: P1 — the owner's ask (2026-12-20: «все артефакты после релиза должны работать на JRE»)
status: done (2026-12-20)
---

## Why

The bare-JRE guarantee landed in pieces across 2.2.0/08 (the FP-3 plugin) and
2.3.0/64 (the tools-jar CI job), but the CONSUMER story — «my product built on
xdstorage must run on a JRE; here is exactly how» — had no explicit write-down
for the evaluating teams and no fresh verification on the 2.3.0 tree (the
verifier script dated to the 2.2.0 round).

## The acceptance

- [x] **THE LIVE VERIFICATION** (`examples/quickstart/run-on-jre.sh` on the
      current tree, JDK 21 build → jlink runtime): the plugin generated
      **42 wrappers inside the consumer jar**; a 65 MB jlink image without
      `jdk.compiler`; the demo answered `QUICKSTART-OK` from a read-only
      working directory AND from a sandbox with a fully read-only root; no
      `./gencode` anywhere; exit 0. The documented flow works on 2.3.0 verbatim.
- [x] **EMBEDDING § Running on a JRE** — the verification stamp + the CI pointer;
      the plugin snippet version 2.2.0 → 2.3.0; the publication note honest
      (2.2.0 on Central, 2.3.0 rides the release).
- [x] **DEPLOYMENT § 2.1 «Продукт на xdstorage под голой JRE»** — the explicit
      three-step consumer recipe (the Maven plugin config verbatim / the CLI
      alternative, the jlink line, the run), the failure modes pointer (the
      engine names the fix in the refusal message), the verification stamps.
- [x] **CI**: the `bare-jre` workflow carries the tools-jar smoke (a real
      Adoptium JRE, javac asserted absent, write→read→FTS); the consumer flow =
      `run-on-jre.sh` (runnable anywhere; the sandbox leg needs bubblewrap and
      degrades gracefully).
- [x] The dead cross-link fixed: the script's header referenced the README
      section the 57 rebuild removed → EMBEDDING § Running on a JRE.
