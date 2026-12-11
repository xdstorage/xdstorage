# EXPERIENCE-DIRECT — working with the database folder directly: what works, what surprises, what to ask for

The account from the direct-folder work: the raw audits without the
application, the repair stories (the pre-fix enum-index folders), the copy and
portability rounds, the failure-cell testing (the torn base + the intact
journal), and the agent's read-only inspections. The companions:
[EXPERIENCE-MODEL](EXPERIENCE-MODEL.md), [EXPERIENCE-APPS](EXPERIENCE-APPS.md),
[EXPERIENCE-TOOLS](EXPERIENCE-TOOLS.md).

## What is convenient

- **THE headline: the folder is human-readable.** The records are YAML
  mappings (`data/<Class>/<Class>-<n>.yaml`, the fields with the types and the
  values), the canonical form since 2.2.0 (2-space indent, LF, the stable key
  order) — `python-yaml`/`yq`/`grep` read every folder directly. We audited
  560 records with grep during the pipeline runs and reviewed the model
  evolution by eye.
- **MODEL.yaml in the folder root** — the machine-readable inventory (the
  classes, the fragment size, the id-block note); the agents orient without
  the application.
- **`verify()`** walks the folder and names the findings; `backupTo` produces
  a self-contained copy that opens as its own storage anywhere (and rewrites
  the legacy recorded prefixes).
- **The journal**: `journalWrites(true)` gives the crash recovery; the torn
  base + the intact journal cell was TESTED (the replay restores) and the
  base-failure-with-journal cell fixed (the loud refusal when the journal
  carries nothing — the DE-VACUUM fix).
- **The portability**: a folder copied by hand (CLOSED) opens as itself — the
  resource ids are storage-relative since PORTREL; the tails-only naming +
  the one-time anchor survived the real moves.
- **The repair is possible with the hands**: the enum-misordered index trees
  are detected and healed at the first find (2.2.1+); on the older engines the
  two tree files removed with the storage closed turn the index into the
  rebuild-from-zero path. The structure is small enough to UNDERSTAND.

## What surprised us

- **The fragments, not the files**: one YAML per RECORD is the intuition; the
  reality = up to `fragmentSize` records per fragment file inside an
  `objects:` list. The tools (`export-data`) or a STRUCTURE-ONLY reader are
  the safe readers.
- **The typed reader instantiates the classes the files name** — reading a
  foreign folder with the application's classloader crosses the trust
  boundary (the trust set = the union of the opened folders' declared
  classes). The raw audits use the structure-only reader.
- **The field order in the records is alphabetical**, not the declaration
  order — the diff reviews compare the sorted keys.
- **The lock file persists after the unclean deaths** — it is a RECORD, not a
  held mutex; the holder is named by `fuser`/the /proc cmdline walk.
- **The while-open copy**: `cp -r` of a LIVE folder = a torn snapshot; the
  in-band `backupTo` exists exactly for this. The closed folder copies by
  hand stand alone.
- **The structure dir + the id counters** (`structure/XdStorageLongIdCounterRecord.yaml`)
  — the id allocation state lives outside the class data; the hand-edits of
  the records do not disturb it, but the id expectations do not survive the
  cherry-picked record deletions.

## The recipes

**The safe raw read** (the verified agent recipe):
1. Read `MODEL.yaml` — the class inventory;
2. `ls data/<Class>/` — the fragment files;
3. Parse the fragments with a structure-only YAML reader (the mappings of
   the field/type/value); NEVER load them through the application's
   classloader unless the folder's classes are the trust set;
4. Cross-check against `inspect --json` from the tools.

**The repair with the hands** (the verified on the enum folders):
the storage closed → the two index files removed
(`indexes/XdStorageBTree/XdStorageBTree-<Class>-<index>.yaml` + the matching
`…-key_<index>.yaml`) → the open rebuilds the tree from the records. The
2.2.1+ engines detect and heal the enum misorder without this.

**The copy discipline**: the closed folder → `cp -r` stands alone; the live
folder → `backupTo` only. The verify after any hand copy.

**The failure drills** (the confidence builders, all tested): the torn base +
the intact journal → the replay restores; the power-loss mid-commit → the
journal replays when either folder opens; the lock left by the dead process →
delete the file (it is a record, not a mutex) after confirming no holder.

## What is missing — the asks

- The `verify` coverage of the inspect-parity (the records vs the
  indexEntries mismatch) — today the two tools answer separately
  (tasks/2.3.0/11 item 3);
- The documented failure-cell matrix as a first-class doc (the cells live in
  the task files today);
- The raw-record schema doc per simple type (the text forms — partially in
  GUIDE § Serialization, the field-order note in MODEL.yaml itself).

## The boundary honesty

The direct work = READ-FREE, WRITE-THROUGH-THE-APP: every write outside the
engine (the hand edits, the hand deletes) bypasses the indexes, the FK trees
and the journal. The engine owns every write; the hands own every read. The
one sanctioned exception: the tree-file removal with the storage closed (the
rebuild-from-zero path).

## The discipline became a tool (2.3.0/14 DBSHELL)

The grep-driven, read-only-by-discipline work this document describes is now the
shell's DEFAULT: `xdstorage shell <folder>` opens ONE storage read-only — find/get/
count through the declared indexes, verify/backup in-session — and the write path
(`edit`) stays locked behind `--write`, through the engine, so the indexes, the FK
trees and the journal stay maintained. The raw-folder reading above remains the
ground truth (MODEL.yaml tells what the data is); the shell just removes the JVM
starts and the hand-edit temptation.
