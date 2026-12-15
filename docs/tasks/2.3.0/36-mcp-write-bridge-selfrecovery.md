---
title: "[2.3.0][MCPWRITE] Write bridge for llama-ui (seat-friendly proxy) + journal self-recovery on garbage-after-EOF"
labels: [2.3.0-train, agents, mcp, durability]
status: open (THE WRITE-BRIDGE HALF LANDED 2026-12-14: the seat-friendly proxy —
--write + MCP_WRITE_URL keeps the server a read-only mount and relays storage_write's
gated payload to the seat-holder (573656d7); the relay failures = the honest isError;
verified end-to-end through llama-ui. THE JOURNAL SELF-RECOVERY ON GARBAGE-AFTER-EOF
= STILL OPEN. Filed 2026-12-14 from the live llama-ui incident — the torn journal happened FOR REAL, the manual surgery worked, the self-recovery is the missing feature)

## Summary

Two connected deliverables from the live llama-ui MCP integration day:

1. **The write bridge (LANDED, needs the squash-review)**: XdMcp `--write` + `MCP_WRITE_URL` = the seat-friendly proxy — the server stays a read-only mount (no seat grab beside the writer sidecar) and `storage_write` relays the gated payload to the seat-holder's `/write` verbatim (the same contract, the same audit). The inputSchema is REQUIRED on every tool (the strict relays reject the schema-less ones). The supervisor (scripts/mcp_bridge_supervisor.sh) respawns the bridge — the mcp-proxy crashes entirely on the abrupt client disconnects mid-SSE (their bug family), and `--pass-environment` is mandatory (it sanitizes the child env by default and DROPPED MCP_WRITE_URL — the --write child grabbed the seat, hit the honest lock refusal, died).

2. **Journal self-recovery on garbage-after-EOF (the missing feature)**: a kill mid-journal-append leaves a torn fragment AFTER the last `# xdstorage-eof` sentinel. The documented design discards everything after the LAST sentinel — but the live case refused instead: the fragment after the EOF parsed as a valid batch START followed by the incomplete body → the «corruption in the middle» branch → the replay REFUSES → the base doesn't open without manual surgery. The live case happened twice in one day (the shell reaping the sidecar mid-append; the abrupt kill).

## Acceptance

- [ ] The tokenizer: garbage after the LAST sentinel that cannot form a complete batch = treated as the torn tail (discarded with the WARN naming the bytes), NOT the middle-corruption refuse. The genuine middle corruption (a complete batch followed by the complete batches) still refuses.
- [ ] The fixture: the real torn journal preserved at ~/journal-rescue-backup.yaml (15 serial blocks, 14 torn generations — the multi-kill day). The pin: this exact file opens, the valid serials replay, the torn tail discarded, the WARN names the cut point.
- [ ] The open-time self-heal: the recovered journal rewritten to the disk (the truncated form) so the NEXT open is clean without the second recovery pass.
- [ ] The write bridge: the storage_write through the MCP → the proxy → the seat-holder lands the record (the live probe passed: the save+delete round-trip through CORS:9901 → :9900 → XdMcp → the sidecar).
- [ ] The docs: EMBEDDING/DURABILITY map rows updated (the self-recovery semantics).

## References

- The live incident: the multi-torn journal (15 blocks, 14 torn generations — the shell reaping + the abrupt kills in one day); the manual surgery = the truncation at the LAST complete EOF (the working recipe to automate).
- docs/tasks/2.2.0/06 WAL — the batch trailer, the sentinel, the two failure cases.
- The durability map (P2-1 recovery recipes) — this task = the first live-fed recipe.
- The base notes: llama-ui-mcp-experiment, inputschema-required-fix, qwen-feedback-mcp-tools (the incident in the model's own words).
