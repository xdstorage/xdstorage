---
title: "[2.4.0][MVCC][F1] The multi-version read view — a snapshot reader sees one consistent state across records"
labels: [2.4.0-train, engine, mvcc, critical]
status: open (2026-12-22) — the 2.4.0 train's HEAD task; reopened from 37 (the REFUTED verdict was wrong: 3/3 red on main)
---

## The defect (confirmed 2026-12-22, 3/3 with the disabled deactivated)

A reader whose snapshot predates two commits of DIFFERENT records is
served a mixed state (x=990 y=1000 z=1000) — no committed transaction
ever produced it. The record keeps ONE prevObject: the second commit
overwrites the version the live snapshot needs.
The pin: `XdStorageSnapshotIsolationPinTest#snapshotReaderSeesOneConsistentState`
(@Disabled with the reference).

## Why critical for the agent memory

An agent reads a PACK of records in one transaction and must never see a
«memory» that never existed. This is the difference vs the Markdown files
— the product's own promise.

## The design round first

- store the versions the LIVE snapshot needs (the per-tx version chain),
  vs the loud refusal («the snapshot is stale — re-read»);
- the memory contract note either way (GUIDE + LIMITATIONS.md);
- the deterministic green pin = the ONLY closing criterion.

## The acceptance

- [ ] the design note → the owner's approval;
- [ ] the fix or the loud refusal, the contract documented;
- [ ] the pin green 3/3 without the deactivation hacks;
- [ ] the full estate green.
