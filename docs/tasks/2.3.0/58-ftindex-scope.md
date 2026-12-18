---
title: "[2.3.0][FTIDXSCOPE] FTS по имени индекса — find(cl, indexName, ...) скоупит выдачу по атрибуту index аннотации @XdStorageFullTextSearchField"
labels: [2.3.0-train, P1, fts, agent-surface]
status: done (2026-12-18, main: the red-first pins XdStorageFullTextIndexScopeTest 2/0 (the dual-index fixture — the alpha word leaked into the beta scope before), the engine 2296/0/0, the FTS pack 49/0/0, the tools 68/0/0 over the fresh shade)

## Summary

The maintainer caught the gap: «FTS по какому-то конкретному индексу не умеет
искать». The audit confirmed TWO dead surfaces creating the false impression of
the scoping:

1. the facade `find(cl, indexName, ...)` accepted `indexName` and silently ignored
   it — the in-code comment said «reserved for the multi-index future»;
2. the annotation's `index` attribute was collected into the metadata
   (`XdStorageObjectFieldInfo.ftsIndexName`) and never read by anything.

The model estate (the MCPCOMMON domain model) declares three named indexes
(task-index / document-index / skill-index) — the names implied the scoping that
did not exist; the dangerous case = a class with the fields in DIFFERENT indexes:
the caller passes indexName, believes the scope, the answer mixes everything.

## The design (the query-time filter, no index-format change)

- the hit carries `matchedFields` — the FTS fields of THE document holding at
  least one matched form (collected in the enrichCard pass, the same walk the
  best-field attribution already did — no extra resolution);
- the manager's `find` gains the `(cl, indexName, ...)` overload: a hit stays
  only when its matched fields intersect the named index's fields of the hit's
  own class;
- `null`/blank = all the indexes (the legacy behavior); an unknown name answers
  empty (the natural strictness — no exception);
- query-time over the RESOLVED documents — the catalogue format untouched, no
  rebuild, the older bases work as-is.

## The surfaces (the twins)

- the facade: all four `find` overloads forward indexName; the javadocs fixed
  (the @param carried the load()'s copy-paste «declared search indexes» — now
  the honest FTS contract);
- the MCP `storage_fulltext_search`: `index?` (the schema + the dispatch);
- the sidecar `/fts`: `index=<fts-index>` (the 400-hint updated);
- the shell: `ft <terms...> [--and] [--index=<fts-index>]` (the answer line
  echoes `[index=…]`).

## Docs

MODEL-GUIDE §9.1 (the index-name scope bullet), AGENT-ACCESS-GUIDE (/fts row),
MCP_DOCUMENTATION (storage_fulltext_search row), SHELL-GUIDE (ft row).

## Acceptance

- [x] The red-first pins: `XdStorageFullTextIndexScopeTest` 2/0 — the scoping,
      the null/blank = all, the unknown = empty
- [x] The FTS pack regression: 49/0/0
- [x] The engine estate: 2296/0/0 (13 skipped, the pre-existing skips)
- [x] The tools estate over the fresh shade: 68/0/0
- [x] The docs sweep: the four rows

Estimate: 1 sess (the actual = one evening round).

## References

- the maintainer's question 2026-12-18: «FTS по какому-то конкретному индексу
  не умеет искать?» — the audit: the facade comment «reserved for the multi-index
  future» + the unread `ftsIndexName`;
- docs/tasks/2.3.0/47 (the FTS base), docs/tasks/2.3.0/49 KB-DOMAIN (the model
  with the three named indexes = the feature's first client);
- docs/MODEL-GUIDE.md §9.1 — the contract.
