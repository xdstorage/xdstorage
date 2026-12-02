---
title: "[2.2.0][PORTREL] Storage-relative persisted paths: stop recording the open-time folder spelling, re-anchor at open"
labels: [2.2.0-train, P2, engine, storage]
status: open (2026-12-02: SCHEDULED to the 2.2.0 TAIL by the maintainer — after the 05/50 lines settle, before the RC; overrides the 2.3.0 recommendation)
---

## Summary

The engine persists resource ids as VERBATIM strings — the open-time folder spelling plus
the relative tail (`XdStorageResourceNamingService.getResourceId`: `folder + "/" +
data/<Class>/…`). The id-index records, the structure records and the commit journals all
carry these strings. Probed live (2026-11-29, one entity per spelling, the id-index file
dumped):

- opened `./probe-rel-db` → the record stores `value: './probe-rel-db/data/BinFeasEntity/BinFeasEntity-u1.yaml'`
  (a CWD-anchored spelling, NOT a storage-folder-anchored one);
- opened `/tmp/pathprobe/probe-abs-db` → `value: '/tmp/pathprobe/probe-abs-db/data/…'`;
- a `cp -r` of the absolute-spelled folder to a new path carries the ORIGINAL path in its
  index files — the copy's reads/writes redirect into the original folder.

## Why

1. **The copy redirect is a footgun with a corruption edge.** Opening a copied folder while
   the original still exists redirects every data access back to the original's files; the
   copy's own folder lock does NOT cover the original — copy + original opened
   concurrently is two writers on one file set, the exact class the single-writer contract
   exists to prevent. The official `backupTo` path is safe today (its `FilesCopy.relocate`
   text-rewrites the recorded prefix), and the "takeover" workaround (move the original
   aside, put the copy in its place) works — but `cp -r` + open is a trap.
2. **The relative spelling anchors to the process CWD, not the storage folder** — a moved
   CWD breaks a folder that never moved.
3. **Containers**: a volume's in-container path differs from the host path — copying data
   out of a volume and opening it on the host fails to resolve.
4. **Recovery coupling**: COMMIT_ATOMICITY_DESIGN §3 already discloses that any recovery
   design must not assume a copied folder is self-contained.

## Scope

1. The design round FIRST (persisted-metadata semantics — the JRNLNAME/LAYOUTMIG class):
   what stays on disk (`data/<Class>/…` — storage-relative), what the naming service
   anchors at open, and the compat chain for every recorded spelling found in the wild
   (absolute; CWD-relative; backupTo-rewritten) — read-compat with the loud INFO at the
   first rewrite, the house pattern.
2. The re-anchoring: every read of a persisted resource id strips the recorded prefix and
   re-anchors to the open folder; new writes record the storage-relative form only.
3. The compat/one-time-rewrite pass at prepare (the JRNLNAME settle pattern).
4. `FilesCopy.relocate` simplification (the prefix rewrite becomes a no-op for
   new-format folders; kept for the legacy read-compat).
5. The tests: the copy-relocation round-trip (copy → open the copy → the data goes to the
   COPY, the original untouched — red-before on today's tree), the CWD-move round-trip,
   the legacy-folder compat matrix (both spellings), the backup/re-restore walk.
6. EMBEDDING § Files and durability + the format-compat table gain the path-form
   statement; CHANGELOG.

## Out of scope

The id→fragment addressing format itself (the id-index still stores one string per
record); the multi-process contract (unchanged); the marker format version (the change is
additive at the string level — no bump).

## Acceptance criteria

- [ ] The copy-relocation round-trip: copy → open the copy → read/write land in the copy
      (red-before proven on today's tree with the probe).
- [ ] The CWD-move round-trip: a relative-spelled folder opens from another CWD.
- [ ] The legacy compat: a folder recorded with an absolute spelling (the golden fixture)
      opens, migrates loudly at the first prepare, and verifies clean.
- [ ] `verify()` reports unrelocated legacy spellings as WARNINGS until migrated.
- [ ] The full suite ×3 + the recovery family (kill-9/torn-tail) green.

Estimate: ~2–3 sessions (design round + the re-anchor + the compat/tests).

## References

- The live probe 2026-11-29 (this file's Summary; the dump evidence re-generates in a
  10-line main against the current classes)
- docs/tasks/2.1.0/24 (JRNLNAME — the same-session discovery: "ABSOLUTE PATHS IN
  STRUCTURE METADATA … copies relocate only via takeover")
- docs/analysis/COMMIT_ATOMICITY_DESIGN.md §3 (the recovery coupling)
- docs/tasks/2.2.0/04 (OSPATH — the adjacent OS-sensitivity audit; this task owns the
  RECORDING form, not the separator/lock semantics)
