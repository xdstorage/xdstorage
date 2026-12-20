---
title: "[2.3.0][MIXEDKEY] The mixed-key FK coverage — the String-id parent + the auto-Long children: the identical behaviour to the same-key verified, no CCE; the delete nondeterminism filed (70)"
labels: [2.3.0-train, engine, foreignkey, coverage]
status: done (2026-12-20) — the pin landed; the original «mixed-key CCE» hypothesis REFUTED
---

## The verification (the estate gap closure — the FK estate used the same-typed ids)

`XdStorageMixedKeyFkPinTest` 1/0 — the mixed shape (the parent uuid-String id + the
auto-Long children through the AutoSave/FK cascade):
- the cascade save + the reload by the string id + the children hydrated ✓;
- the two-step child removal (the collection removal + the parent update dissolves
  the pair → the orphan record = the app's explicit delete) ✓;
- the direct delete = the shape-dependent/veto observation recorded honestly (the
  nondeterminism → FILED as 70);
- the same-key control probe = the IDENTICAL failure/behaviour — the type
  independence confirmed both ways.
