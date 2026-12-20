---
title: "[2.3.0][MCPPROTO] The MCP protocol trio from the external user — the Windows stdout encoding, the RFC 8259 escapes, the error-reply id"
labels: [2.3.0-train, tools, mcp, bug, real-user, windows]
status: THE FIXES DONE (2026-12-21 revision) — the external user's PR MERGED to main (the author lexxrz-code, 8 commits «MCPPROTO (2.3.0/75)»: the UTF-8 stdout + the pin, the \b/\f parse + the pin, the JSON-null error id + the pin, the encoding note at the one-jar launch). THE REMAINING = the CI Windows job for the tools (the platform-default-encoding defects are verifiable only where the default is not UTF-8)
---

## The source

The external user's second report (2026-12-21, the same Windows 11 / JDK 17
deployment as 74). All three = the protocol-level defects their strict client
caught; together they looked like «the server hangs» while it answered in
milliseconds.

## The findings (verified in the code, 2026-12-21)

1. **THE STDOUT ENCODING** (`XdMcp.java:70`): the session loop reads stdin as
   the explicit UTF-8 (`new InputStreamReader(System.in, StandardCharsets.UTF_8)`)
   but writes with `System.out.println` — the SYSTEM encoding. On the Russian
   Windows + JDK 17 = cp1251: the UTF-8 JSON-RPC stream is invalid from
   `initialize` on (the tool descriptions carry Cyrillic); a strict client
   fails the handshake. The workaround `-Dfile.encoding=UTF-8` heals; JDK 18+
   (JEP 400) defaults to UTF-8 and never sees it. **The fix = the explicit
   UTF-8 PrintStream over FileDescriptor.out for the protocol output**
   (the JSON-RPC over stdio = UTF-8 by contract, never the platform default).
2. **THE RFC 8259 ESCAPES** (`XdAgentJson.java`, the string-unescape switch):
   `\b` (U+0008) and `\f` (U+000C) fall to the default «the unknown JSON
   escape» → the IllegalArgumentException. The user's import stalled on a note
   whose body carried U+000C. Per-element probes: `\f`/`\b` throw; `\u000c`,
   `\/`, `\n` pass. **The fix = the two escape arms; the serializer side must
   be audited too** (a body with a raw control char = the invalid JSON on the
   way back — escape the control range on write).
3. **THE ERROR-REPLY ID** (`XdMcp.java:826`): `reply.put("id", id == null ?
   "null" : id)` — the LITERAL STRING «null» instead of the JSON null. The
   client correlates the replies by the id, finds nothing, waits to the
   timeout. **The fix = the JSON null** (the serializer's null sentinel —
   XdAgentJson already writes `null` for the null values in the result path;
   the error path must go through the same shape).

## The acceptance

- [x] **the user's PR MERGED** (lexxrz-code, 8 commits: the UTF-8 replies +
      the pin; the `\b`/`\f` parse + the pin; the parse-error JSON-null id +
      the pin; the encoding note at the one-jar launch) — the integration =
      on top of the 73-80 wave; THE MERGED-STATE GATES = certified by the
      2026-12-21 revision run;
- [ ] the CI Windows job for the TOOLS (see below) — the protocol fixes are
      verifiable only where the platform default is not UTF-8 — **the LAST
      open item of 75**;
- [x] the Windows/encoding note in MCP_DOCUMENTATION (the one-jar launch
      section — the user's commit added it).

## The CI gap (the finding 7 from the same report)

The Windows CI leg builds the ENGINE only. The tools + the MCP bridge on
Windows verify NOBODY — and the findings 1–3 are exactly the Windows-shaped
defects. **The acceptance = the CI job: the tools build + the mcp stdio
handshake smoke on windows-latest** (the initialize round-trip = the Cyrillic
survives; the JDK 17 matrix).
