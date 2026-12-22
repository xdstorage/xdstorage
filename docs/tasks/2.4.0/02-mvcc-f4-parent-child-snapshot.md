---
title: "[2.4.0][MVCC][F4] A parent must not enumerate a child already deleted by another commit"
labels: [2.4.0-train, engine, mvcc, fk, critical]
status: open (2026-12-22) — reopened from 40 (the REFUTED verdict was wrong: 300 of 7 306 reads red on main)
---

## The defect (confirmed 2026-12-22)

The FK churn stress (`XdStorageForeignKeyChurnStressTest#
readerNeverSeesAListedChildMissing`, @Disabled): under the concurrent
attach/detach/replace churn, 300 of 7 306 read transactions saw a parent
listing a child that does not load in the same transaction. The parent's
list = the stale snapshot; the child's removal = the newer commit.

## The acceptance

- [ ] the same multi-version read view as F1 (the shared design);
- [ ] the pin green on the churn stress;
- [ ] the contract note: the visible state = one committed state.
