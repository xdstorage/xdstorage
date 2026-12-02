---
title: "[2.2.0][PORTREL] Storage-relative persisted paths: stop recording the open-time folder spelling, re-anchor at open"
labels: [2.2.0-train, P2, engine, storage]
status: done (2026-12-02: the design round delivered + the maintainer's implementation word the same day — «Делаем; ленивая миграция; relocate оставим»; the implementation landed on feature/2.2.0-portrel: 219dc1b the core, 97d3ffc the verify scan + the compat matrix, the docs pass; the gates below)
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

## Design note (2026-12-02, the design round — implementation gated on the maintainer's word)

Code-verified on `feature/2.2.0-portrel` @ main `178c4d9`. The line numbers are evidence
anchors, not API.

### 1. The persisted-path inventory

Recorded-string CARRIERS — the strings that reach disk and outlive the session:

| # | Site | What is recorded | Written when | Read when | Breaks on move (today) |
|---|---|---|---|---|---|
| C1 | The id-index trees, BOTH backends: BTree `XdStorageBTreeIndexResource:765` (`tree.insert(objectId, resource.getResourceId())`), Hash `XdStorageHashIndexRecord.resourceId` | the data-resource path string = the verbatim open-time folder spelling + the tail | every save (the id→fragment insert); the values ride the tree's base files AND its journals (the tree itself is a persisted object) | EVERY load/update/delete by id: the value → `XdStorageResourcesManager.createResource` → `XdStorageResource.getFileName()` (`resourceId.toString()`) → `new File(...)` | the File resolves into the ORIGINAL folder (a copy redirects; two writers) or nowhere (a moved folder / a moved CWD) → the lookups miss |
| C2 | The search index records — `XdStorageSearchIndexRecord.resourceId`, set at `XdStorageSearchManager.setIdentifyableInformation` | the same data-resource path string | at index time | the search read path (`lockResource(object.getResourceId())` → the same manager → the same File) | the same redirect/miss class |

NOT carriers — each verified against the code, so the redirect panic must not spread:

| Site | What is actually stored |
|---|---|
| Structure records (`XdStorageClassStructure`) | type (FQCN), policy, fields, indexes — no paths |
| The tx-commit journal (`XdStorageTxCommitJournal.appendCommitMarker`) | `serial` + transaction id only |
| FK trees (`XdStorageForeignKeyResource`) | parent/child ids only |
| Per-resource data journals (`XdStorageYamlCommitJournal` record = serial/op/id/object) | the record payload; the resource path is implied by the journal file's own location, re-derived at open |
| `.xdstorage.meta` (`XdStorageFormatMeta`) | formatVersion / format / storage NAME / libraryVersion / createdAt — no paths; there is NO folder-uuid identity file |
| The lock file (`XdStorageFolderLock`) | holder pid + opened date |
| The engine's own resource naming (`XdStorageResourceNamingService` — all 5 methods) | re-derived at EVERY open from the naming service — always consistent, never stale (this is why index/structure resources never redirect) |

The naming service is the SINGLE generation choke point: every method concatenates
`folder + "/" + tail` with `folder` = the open-time spelling verbatim
(`XdStorageServicesLocator:117`). The stale strings enter the world only through C1/C2,
both seeded from naming-service outputs.

### 2. The design: storage-relative recording + the anchor + the tail-cut re-anchor

**D1 — the new recorded form.** The naming service stops embedding the folder: the five
methods return the STORAGE-RELATIVE TAIL only — `data/<Class>/…`, `indexes/<Class>/…`,
`structure/<Class>…`, `data/<Class>/journal` — forward slashes ALWAYS (legacy values were
also built with `/`, so the tail grammar is uniform across eras). The tails become the
id-index values (C1) and the search record ids (C2) automatically — both are seeded from
naming-service outputs, no carrier-site edits needed on the write side.

**D2 — the anchor.** Computed ONCE at open in `XdStorageServicesLocator` (next to the
existing `new XdStorageResourceNamingService(folder, …)`): the open folder spelling →
`toAbsolutePath().normalize()` — absolute, CWD-independent, no IO, symlinks preserved as
spelled (the user's spelling keeps working; toRealPath is deliberately NOT used — its IO
cost buys nothing because the design never string-compares the recorded prefix against
the anchor, which also makes Windows case-insensitivity a non-issue: the OS resolves the
final File, we only join strings).

**D3 — the tail-cut re-anchor (the compat heart).** The recorded string becomes a file
ONLY at `XdStorageResource.getFileName()` (C1 and C2 both funnel through it — the search
path locks/reads via the same manager). That one method gains the normalizer:

- NEW form: the value starts with `data/`, `indexes/` or `structure/` → join `anchor + "/" + value`. Fast path, no scan.
- LEGACY form (any of the three): locate the LAST occurrence of `<root>/<ExpectedClass>/`
  for the resource's own class and root (`data/<Class>/`, `indexes/<Class>/`,
  `structure/<Class>.`) — the EXPECTED class is always known at the read site — cut
  everything before it, join the anchor. The prefix (absolute, `./db`, a backupTo-rewritten
  copy path, whatever) is discarded WITHOUT being trusted or compared. One rule covers all
  three legacy spellings and any future verbatim spelling. The first legacy cut on a
  resource logs INFO once (the house read-compat loudness).

The quoting is transparent: the normalizer sees the DECODED string after the YAML/XML
reader parses (post-quote, post-entity) — no text rewriting anywhere on the read path.

**D4 — the recorded-tail write boundary.** The other naming-service consumers that do
file IO (the journal dir, the structure/index resource files) resolve through the same
anchor join. The engine's resource-identity maps (the tx resource sets, the
acquisition-order tie-break at `XdStorageTransaction:690` sorts by
`String.valueOf(resourceId)`) keep working unchanged — any consistent total order
satisfies the convoy fix; tails are consistent within a session.

### 3. The compat matrix

Three legacy spellings × four open scenarios, with D3 in place. "Reads" = resolves to the
in-folder file via the tail cut; "migrates" = the next write of that record persists the
new tail form (lazy, D5); nothing loudly refuses — refusals stay the downgrade-marker
gate's job, untouched.

| recorded \ opened | same folder | a `cp -r` COPY | after a CWD move | after a parent rename |
|---|---|---|---|---|
| absolute `/old/abs/db/data/…` | reads (tail cut) | **reads IN THE COPY — the redirect dies at the read layer** | reads | reads |
| CWD-relative `./db/data/…` | reads | reads | reads | reads |
| backupTo-rewritten `<copy>/data/…` | reads (already own prefix) | reads | reads | reads |
| NEW tail `data/…` | reads | reads | reads | reads |

Migration visibility, not migration silence: `verify()` reports every unmigrated legacy
spelling as a WARNING (§5); the INFO log names the first cut per resource.

### 4. The index-tree decision: re-anchor on read, NOT rebuild at open

- **Rebuild at open** (scan the tree, rewrite every foreign-anchored value): an O(N)
  write pass on the first open after the upgrade — at N50k that is a full id-index
  rewrite per migrated folder against the measured scan/reload economics (the 05 step-4
  numbers: a full base re-parse is the ×10–20 class of cost). Every open pays a check;
  a big folder pays a big write. REJECTED.
- **Re-anchor on read (CHOSEN)**: the tail cut is a string op at the existing choke
  point — nanoseconds per lookup, zero open cost, zero write amplification. Migration is
  LAZY (the JRNLNAME settle discipline): a value is rewritten to the tail form when its
  record is next written; a tree is fully rewritten when the tree is next checkpointed
  with changes. Unmigrated values keep working through D3 forever — the compat chain
  never expires.
- **Optional accelerator (the user's call, §7):** a one-shot rewrite pass at the first
  open of a legacy folder (or an explicit CLI/compact hook) for deployments that want
  verify() clean immediately. Default: lazy-only.

### 5. The verify() story

Today the verifier is structural/tokenizer-level and never resolves a recorded value —
**a redirect copy verifies CLEAN** (a gap this task closes). PORTREL adds a value-level
scan of the id-index/search record values (the verifier already reads these files at
tokenizer level):

- new-form value, the tail exists in-folder → OK;
- legacy value, the tail exists in-folder → WARNING "legacy path spelling (migrates on
  the record's next write)";
- any value whose tail does NOT exist in-folder → the existing missing-file finding,
  annotated with the redirect shape when the recorded prefix exists on disk outside the
  folder ("the record resolves outside this folder — the copy-redirect shape");

### 6. The delta plan (sessions)

1. **This session** — the design round (this note), the branch, the STOP-POINT.
2. **Session 2 (~1.5–2 sess)** — pins red-before FIRST on today's main: (A) the `cp -r`
   copy redirect (the 2026-11-29 probe as a deterministic test — the copy's writes land
   in the ORIGINAL); (B) the relative open + the CWD move + reopen → the lookups miss;
   (C) the legacy golden folder (absolute spellings) survives the parent rename (red
   today, the compat cell); (D) the backupTo copy stays self-contained (green today —
   the pin GUARDS the property through the change). Then D1–D4 (the anchor, the tails,
   the tail-cut normalizer, the INFO) → the pins green → the full gate ×3.
3. **Session 3 (~1 sess)** — the verify() value scan + the compat-matrix tests (the
   three golden legacy fixtures: absolute / CWD-relative / backupTo-rewritten, each
   opened under all four scenarios that matter) + the `FilesCopy.relocate` disposition +
   EMBEDDING/GUIDE (the copy story flips: `cp -r` becomes SAFE, the "backupTo only"
   mitigation rewritten) + CHANGELOG [Unreleased] §Changed (the recorded-form change
   disclosed) + the doc-contract green.

`FilesCopy` disposition: `relocate` stays for the LEGACY sources (a copy of a 2.x folder
still rewrites its recorded prefixes so the on-disk strings do not name the original);
for new-format folders nothing matches → a natural no-op → `copyStorage` becomes a plain
tree copy + the lock-file skip. Removing the `recordedPrefix` plumbing entirely is a
follow-up AFTER the compat window (not 2.2.0).

### 7. The questions to the maintainer (the STOP-POINT)

1. **The implementation word** — proceed per this note (D1–D4, re-anchor on read, lazy
   migration)?
2. **The migration accelerator** — lazy-only (recommended; verify() warnings make the
   unmigrated state visible) vs a one-shot rewrite at the first open of a legacy folder?
3. **`FilesCopy`** — keep `relocate` for legacy sources as described (recommended) vs
   strip the prefix plumbing already in 2.2.0?

## STATUS (2026-12-02, closed the same day the design was approved)

The maintainer approved the note with the two sub-calls: LAZY migration (the
recommended), `FilesCopy.relocate` KEPT for the legacy sources. Landed on
`feature/2.2.0-portrel`:

- **219dc1b — the core.** `XdStorageRecordedPaths` (the pure tail-cut functions);
  the naming service returns tails (the five id methods, forward slashes, no
  prefix); the one-time anchor (`toAbsolutePath().normalize()`, no IO) computed in
  the naming service at open; `toFileName(resourceId, cl)` on the naming-service
  interface; the resolution switched at the five `getFileName()` sites (the data
  resource via the abstract `resolveFileName` helper; the index/FK/search
  resources — standalone classes — via the static
  `resolveRecordedFileName` with their own boundary classes); the hash/search
  journal-dir wraps. **Pins red-before proven on main: 4 red / 2 green → 6 green**
  (`XdStorageRecordedPathsContractTest`: A1 the copy-without-original null, A2 the
  copy writes THE ORIGINAL's file, B the CWD-move child-process pin, C the parent
  rename, the same-spelling guard, D the backupTo keeper).
  **THE DE-VACUUM FIND:** the power-loss matrix `tornBaseIntactJournalInterplay`
  cell passed on the pre-PORTREL tree only VACUOUSLY — its while-open copy
  redirected reads AND the journal replay into the live original
  (`StorageFolderCopy` is a raw walk; task-19's vacuous-pass class again). Exposed
  for real, the torn-base-over-intact-journal recovery NEVER existed: `prepare`
  threw on the base read before the replay. Fixed: the base failure is tolerated
  when journaling is on; the replay restores; the loud refusal is re-thrown (the
  cause chained, the corrupt-escape naming preserved) when the journal carries
  nothing recoverable. `findRegisteredResource` matches the tail form.
- **97d3ffc — the verify scan + the compat matrix.** `verify()` scans the
  recorded-value carriers (the id-index file, `indexes/**`, the id-index journal):
  the unmigrated legacy spelling = the `RECORDED PREFIX` warning; a prefix that
  exists on disk outside the folder = the `REDIRECT SHAPE` finding — the state a
  redirect copy NEVER showed (it verified clean). The golden fixtures
  (`XdStoragePortrelCompatMatrixTest`): the three legacy spellings built by the
  inverse relocate, opened under the relocation scenarios — all read through the
  tail cut; the disk-form pin: a new folder records tails only, no prefix ever.
- **The docs pass** — EMBEDDING (the copy story flips: `cp -r` of a closed folder
  stands on its own; the backupTo contract restated; the compat table's ≤2.1.x
  row), the backupTo/FilesCopy javadocs, CHANGELOG [Unreleased] §Changed.

**Decisions held:** lazy migration only (no one-shot rewrite — verify() warnings
make the unmigrated state visible); `relocate` kept for the legacy sources (a
natural no-op for new-format folders); the marker unchanged (additive at the
string level); the recorded-string carriers stayed exactly C1 (id-index) + C2
(search) — the structure records, the commit journal, the FK trees, the journals,
`.xdstorage.meta` and the lock verified NOT carriers at the design round.

**Gates:** the full suite on the tree with the core: 1871/0f/0e/7sk BUILD SUCCESS;
the final ×3 (docs included) recorded in the commit journal below.

**Follow-ups (not this task):** the recorded-prefix scan covers the YAML carriers;
the search-index journals are scanned at their next base checkpoint (the base
files carry the values); `FilesCopy.recordedPrefix` plumbing strip = after the
compat window.
