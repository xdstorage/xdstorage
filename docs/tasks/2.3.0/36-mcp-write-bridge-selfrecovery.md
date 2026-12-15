---
title: "[2.3.0][MCPWRITE] Write bridge for llama-ui (seat-friendly proxy) + journal self-recovery on garbage-after-EOF"
labels: [2.3.0-train, agents, mcp, durability]
status: done (2026-12-15, main): BOTH HALVES LANDED. THE WRITE BRIDGE: the seat-friendly proxy (573656d7, verified …)
---

> done (2026-12-15, main): BOTH HALVES LANDED. THE WRITE BRIDGE: the seat-friendly proxy (573656d7,
> verified end-to-end through llama-ui). THE JOURNAL SELF-RECOVERY: the tokenizer's
> resync-to-sentinel + the skip-WHOLE-batch-and-continue recovery (the UnreadableRecord batches
> skipped with the WARN naming the loss) + the DESCENDING SENTINEL-PREFIX SELF-HEAL (the middle
> corruption and the multi-generation stacks: the journal truncated to the last clean prefix,
> rewritten to disk — the next open clean; the automation of the incident's manual surgery). The
> semantics note: the genuine middle corruption SELF-HEALS to the clean prefix (the supersede of the
> task-letter's «still refuses» = the owner's self-recovery directive; the trailer disagreement
> still refuses). The REAL incident journal committed as the fixture (journal-rescue-backup.yaml,
> 51KB, 15 sentinels, 14 torn generations) — the pins: XdTxJournalGarbageSelfRecoveryTest (the real
> file opens + the orphan-sentinel tail discarded + the middle self-heals to the clean prefix).
> Filed 2026-12-14 from the live llama-ui incident — the torn journal happened FOR REAL, the manual
> surgery worked, the self-recovery = the automated feature)


## Summary

Two connected deliverables from the live llama-ui MCP integration day:

1. **The write bridge (LANDED, needs the squash-review)**: XdMcp `--write` + `MCP_WRITE_URL` = the seat-friendly proxy — the server stays a read-only mount (no seat grab beside the writer sidecar) and `storage_write` relays the gated payload to the seat-holder's `/write` verbatim (the same contract, the same audit). The inputSchema is REQUIRED on every tool (the strict relays reject the schema-less ones). The supervisor (scripts/mcp_bridge_supervisor.sh) respawns the bridge — the mcp-proxy crashes entirely on the abrupt client disconnects mid-SSE (their bug family), and `--pass-environment` is mandatory (it sanitizes the child env by default and DROPPED MCP_WRITE_URL — the --write child grabbed the seat, hit the honest lock refusal, died).

2. **Journal self-recovery on garbage-after-EOF (the missing feature)**: a kill mid-journal-append leaves a torn fragment AFTER the last `# xdstorage-eof` sentinel. The documented design discards everything after the LAST sentinel — but the live case refused instead: the fragment after the EOF parsed as a valid batch START followed by the incomplete body → the «corruption in the middle» branch → the replay REFUSES → the base doesn't open without manual surgery. The live case happened twice in one day (the shell reaping the sidecar mid-append; the abrupt kill).

## Acceptance

- [x] The tokenizer: garbage after the LAST sentinel that cannot form a complete batch = treated as the torn tail (discarded with the WARN naming the bytes), NOT the middle-corruption refuse. — THE EVOLVED SEMANTICS: the record-body damage inside a closed batch = SKIPPED WHOLE (the WARN) + the later batches replay; the multi-generation/middle stacks = THE DESCENDING PREFIX SELF-HEAL (the truncation to the last clean prefix, rewritten to disk); the trailer disagreement still refuses. (The task letter's «still refuses» for the middle = superseded by the owner's self-recovery directive — the automation of the manual surgery.)
- [x] The fixture: the real torn journal preserved — COMMITTED to the test resources (journal-rescue-backup.yaml, 51KB, 15 sentinels, 14 torn generations). The pin: this exact file opens, the valid serials replay, the torn tail discarded. (The home copy stays; the repo copy = the CI-portable fixture.)
- [x] The open-time self-heal: the recovered journal rewritten to the disk (the truncated form) so the NEXT open is clean without the second recovery pass. — the descending prefix scan writes each tried prefix; the winning prefix stays.
- [x] The write bridge: the storage_write through the MCP → the proxy → the seat-holder lands the record. — LANDED 2026-12-14 (573656d7, verified end-to-end).
- [x] The docs: EMBEDDING/DURABILITY map rows updated (the self-recovery semantics).

## The morning after the merge (2026-12-15): the red accounting pins root-caused

The merge (1674dd18 + the f8c93a13 tokenizer hot-fix) left 3 WAL pins red on the
torn-tail accounting. THE ROOT CAUSE — two engine defects, both fixed the same
morning (the WAL test 16/16, the tools fixture 2/2):

1. **`resyncToSentinel` broke its own contract**: the javadoc promises 0 when the
   stream ends before any sentinel, the code returned the skipped-line count —
   so the TRUE torn tail (the damage, a couple of lines, EOF) was masked as a
   skipped closed batch, routed to the end-of-stream refuse, and the descending
   heal truncated to the PREVIOUS sentinel: the tail count came out 0 instead of
   the cut record, and the honest discard branch never ran. Fixed: the EOF
   without a sentinel returns 0.
2. **The forward-serial generation verdict contradicted the evolved semantics**:
   after a skipped damaged batch, the next record with a FORWARD serial raised
   the «genuine middle corruption — refusing» Corruption. The heal could then
   only offer a clean PREFIX — and with the damage in the FIRST batch no clean
   prefix exists at all: the base stayed CLOSED (the exact incident pain this
   task exists to prevent), and the later VALID batches were lost either way.
   Removed (with the end-of-stream UNRESOLVED refuse and the now-dead
   `readRecordSerial`): the evolved semantics = the skip WHOLE + the later
   batches replay; only the trailer disagreement and the exhausted heal refuse.

The pins corrected to the contract: the damaged batch's NEIGHBOURS serve (the
damaged batch is lost whole — the beta batch, not the tail); the torn-tail count
= the cut record ALONE with its serial named (42 from/to — the serial line was
written before the cut); the unknown-class plant keeps the original indent so
the pin exercises the class-resolution failure itself, not the mixed-indent
family. THE GATE CAUGHT THE LAST OLD-CONTRACT PIN the targeted runs missed:
`XdStorageJournalCrashRecoveryTest.aCorruptionWithLaterBatches_RefusesTheReopen`
(the real-crash-folder fixture, the id-index journal's first batch damaged)
still pinned the refuse — rewritten to the evolved semantics; the calibration
also pinned the observable consequence: the damaged batch's own record is lost
FROM THE ID INDEX (the tree stays structurally sound, so no heal rebuilds it)
while its data survives in the data journal — e-2/e-3 serve, the base opens.
(The WAL suite pins the same skip-and-continue on synthetic journals; this pin
= the real-crash-folder twin.) Gate ×3 on the quiet machine = the acceptance
(the stack stopped by stop_all.sh for the run, restarted by run_all.sh).

## References

- The live incident: the multi-torn journal (15 blocks, 14 torn generations — the shell reaping + the abrupt kills in one day); the manual surgery = the truncation at the LAST complete EOF (the working recipe to automate).
- docs/tasks/2.2.0/06 WAL — the batch trailer, the sentinel, the two failure cases.
- The durability map (P2-1 recovery recipes) — this task = the first live-fed recipe.
- The base notes: llama-ui-mcp-experiment, inputschema-required-fix, qwen-feedback-mcp-tools (the incident in the model's own words).
