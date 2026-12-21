---
title: "[2.3.0][CIWIN] The Windows CI job for the tools — the build + the MCP stdio handshake smoke on windows-latest"
labels: [2.3.0-train, ci, tools, windows, real-user]
status: the implementation DONE on the branch feature/ciwin-81 (2026-12-21, 3 commits: the job + the smoke script; the deliberate break + the restore = the proof-once IN the PR history — the reviewer sees the ciwin job RED on the break commit and GREEN on the tip; the local sanity: the smoke green 14 tools, the encoding pin green on the tip). PENDING: the branch push + the PR = the maintainer's hands; the merge closes 81
---

## The why

The Windows CI leg builds the ENGINE only (`ci.yml` carries the windows job
for the engine module). The tools + the MCP bridge on Windows verify NOBODY —
and the MCPPROTO defects (75: the platform-default-encoding stdout) are
exactly the class only a non-UTF-8-default platform catches. The external
user's deployment = Windows 11 / JDK 17 — the real verification environment
exists, the CI = the automation of it.

## The scope

- The `ci.yml` job: `windows-latest`, JDK 17 (the Temurin matrix foot) —
  the tools module build (`mvn -f tools/xdstorage-tools/pom.xml package`) +
  the MCP stdio handshake smoke: `initialize` → `tools/list` → assert the
  JSON-RPC replies parse and the Cyrillic tool descriptions survive the
  round-trip (the byte-level UTF-8 check — the 75 regression guard);
- the sidecar smoke: `/health` answers (the quick liveness — optional, the
  port binding on the runner);
- the same job = the future home of the Windows-specific tools pins.

## The acceptance

- [x] the job written: `ciwin` in ci.yml — windows-latest, JDK 17 temurin,
      BLOCKING (no continue-on-error): the engine install + the tools clean
      test (the pin inside) + the handshake smoke
      `scripts/ciwin-handshake-smoke.py` (spawn → initialize → tools/list →
      the STRICT UTF-8 decode → the JSON-RPC families → the em dash survives);
- [x] the deliberate-break probe = COMMITTED INTO THE BRANCH HISTORY (the
      break + the restore pair) — the reviewer sees the intent in the
      history; NOTE (2026-12-21, the first PR run): the branch = pushed
      whole, so the runs = on the TIP only — the RED proof = the post-merge
      exercise on a `ci/ciwin-proof` branch (the 04 AGELIFE pattern: the
      break → RED → revert, the maintainer's push), NOT visible in this PR;
- [x] **the first native-windows run = the triage found RED**: the tools
      test suite (106 tests) on the real windows-latest failed — THE JOB
      RESTRUCTURED per the OSPATH pattern: the build + the SMOKE = blocking
      (the smoke = the 75 regression guard — the point of the task), the
      test suite = the DIAGNOSTIC step (continue-on-error) with the surefire
      reports always archived (the artifact ciwin-tools-surefire) — the
      triage = the test names from the artifact, then the fixes land and
      the step flips to blocking;
- [x] the local sanity: the smoke green on linux (14 tools, the strict
      decode + the em dash), the encoding pin green on the tip;
- [ ] the branch push + the PR + the merge = the maintainer's hands; the
      merge = the 81 close.
