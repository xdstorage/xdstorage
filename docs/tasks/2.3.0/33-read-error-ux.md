---
title: "[2.3.0][READERR] The misleading read error — a missing entity class on the classpath surfaces as «invalid state of database: error by reading resource», naming the database instead of the class"
labels: [2.3.0-train, engine, ux, agents]
status: done (2026-12-15, main: the honest read-error contract landed — XdStorageClasspathException names the class and the …)
---

> done (2026-12-15, main: the honest read-error contract landed — XdStorageClasspathException names
> the class and the classpath remedy; the pins XdStorageReadErrorUxTest; filed 2026-12-12 from the
> agent-memory experiment: every «broken» surface call was THIS — three debugging rounds burned on
> the corruption- looking message. THE IMPLEMENTATION NOTE: the uncommitted draft in the qwen clone
> (feature/qwen-readerr-main, the CNFE branches in the three resources) was salvaged as the idea;
> the shipped shape differs — the typed exception at the registry's declared-missing branch + the
> A-2 probe, and the draft's XdStorageConnectionException re-introduction was REJECTED (it
> contradicts the settled CONNEXIT 2.3.0/18 surface))


## Summary

An indexed read of a base whose entity class is NOT on the caller's classpath dies:

```
XdStorageException: invalid state of database: error by reading resource
  indexes/XdStorageBTree/XdStorageBTree-MemoryEntry-by_slug.yaml
```

The tree file is VALID — the parse fails inside on the Class-valued field
(`cl: 'io.github.xdstorage.entities.MemoryEntry'` → Class.forName → the
ClassNotFoundException), which the read wrapper converts to the «invalid state»
message. The operator reads it as THE DATABASE IS CORRUPT and starts the recovery
(the agent starts the wrong-direction rounds — the experiment burned three debug
cycles on exactly this).

## What it should say

`the class 'io.github.xdstorage.entities.MemoryEntry' is not on the caller's
classpath — the base declares it (MODEL.yaml); open with the application's entity
classes on the classpath`

— the same shape the tools' trust gate already prints. The read path should
distinguish the ClassNotFound family inside the parse failure and name the class
(the recovery/tooling rounds stop before they start).

## Acceptance

- [x] The read of a base whose declared class is absent from the classpath = the
      error naming THE CLASS and the classpath recipe (not the «invalid state»).
      — THE LAYERS: the registry's declared-missing branch throws
      XdStorageClasspathException («the class 'X' is not on the caller's classpath —
      the base declares it (MODEL.yaml); open with the application's entity classes
      on the classpath»); the three resource read paths pass it through and convert
      the raw CNFE the same way; the search's A-2 «tree missing» probe reads the
      header text through the trusted resolver before claiming the tree absent (the
      derivable structure's unresolvable token = the caller's classpath, not the
      attacker shape — the entity-side trust gate guards the records themselves).
      The pins: XdStorageReadErrorUxTest (the indexed read names the class + the
      recipe; the data load names the class through the trust gate's own frame; the
      genuine truncation keeps the damage-shaped message and never masquerades as
      the missing class).
- [x] The genuine corruption keeps its message (the distinction = the test).
- [x] The agents' guide/README troubleshooting rows reference the new message
      (AGENT-ACCESS-GUIDE § the errors table gained the read-time row; the EXSURF
      named-subtypes list gained XdStorageClasspathException).

Estimate: ~0.5 session.

## References

- the agent-memory experiment (feature/agent-memory): three debug rounds burned on
  this message before the classpath was checked;
- the tools' trust gate — the message shape to reuse.
