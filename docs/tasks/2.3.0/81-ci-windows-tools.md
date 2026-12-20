---
title: "[2.3.0][CIWIN] The Windows CI job for the tools — the build + the MCP stdio handshake smoke on windows-latest"
labels: [2.3.0-train, ci, tools, windows, real-user]
status: open (2026-12-21) — split from 75 (the protocol fixes = done via the merged PR); the last open item of the MCPPROTO story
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

- [ ] the job green on windows-latest;
- [ ] the deliberate-break probe (the encoding regression → the job RED)
      verified once — a CI check never seen red proves the wiring, not the
      catch (the 04 AGELIFE lesson);
- [ ] the push = the maintainer's.
