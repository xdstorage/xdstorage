---
title: "[2.3.0][READERR] The misleading read error — a missing entity class on the classpath surfaces as «invalid state of database: error by reading resource», naming the database instead of the class"
labels: [2.3.0-train, engine, ux, agents]
status: open (filed 2026-12-12 from the agent-memory experiment: every «broken» surface call
was THIS — the classpath without the entity class produced the database-corruption-
looking error and sent three debugging rounds in the wrong direction)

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

- [ ] The read of a base whose declared class is absent from the classpath = the
      error naming THE CLASS and the classpath recipe (not the «invalid state»).
- [ ] The genuine corruption keeps its message (the distinction = the test).
- [ ] The agents' guide/README troubleshooting rows reference the new message.

Estimate: ~0.5 session.

## References

- the agent-memory experiment (feature/agent-memory): three debug rounds burned on
  this message before the classpath was checked;
- the tools' trust gate — the message shape to reuse.
