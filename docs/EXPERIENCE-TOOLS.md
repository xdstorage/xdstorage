# EXPERIENCE-TOOLS — the xdstorage-tools CLI: what works, what surprises, what to ask for

The account from the real usage: the release pipelines (2.2.0/2.2.1), the
live-folder inspections (a 150-task production copy), the damaged-folder
verification, the backups, the migrations, and the agent-driven flows (the
JSON parsed by python dozens of times). The companion:
[EXPERIENCE-APPS](EXPERIENCE-APPS.md), [EXPERIENCE-MODEL](EXPERIENCE-MODEL.md),
[EXPERIENCE-DIRECT](EXPERIENCE-DIRECT.md).

## What is convenient

- **`inspect` is the truth anchor.** When an application layer says «150
  tasks», only inspect told us how many records actually sit in the folder —
  it caught the TME9 index hole every other layer missed. The counts-per-class
  + the index-entry counts = the parity instrument (the app vs the disk).
- **The exit contract is disciplined**: 0 = ok, 1 = the finding (verify on a
  damaged folder answered 1 with the reason), 2 = the usage. Scripts branch on
  it without parsing anything.
- **`--json` everywhere it matters** — parsed by python dozens of times, never
  a surprise; the agent flows live on it.
- **`describe` + `export-data` on a FOREIGN base** — the model inventory and
  the data dump without opening the folder through the application; the
  structure-only reader respects the trust boundary (the typed reader would
  instantiate the classes the files name).
- **`backup` while open** — the quiesced self-contained copy that opens as its
  own storage anywhere (PORTREL: the recorded resource ids resolve wherever
  the copy stands).
- **`verify`** — the honest walker: the damaged fill answered 1 with the reason;
  the open-folder blind spots are DOCUMENTED honestly (task 2.3.0/08 E12).
- **The 2.3.0 additions** — `import-data` (the bulk seed with the batch
  commits; the 914-record run = 1m26s), `fts-rebuild` (the re-embed after the
  analyzer/model changes — the atomic re-index; the 412→0 heal lesson lives in
  the 47 task), `data-diff <a> <b> [--md]` (the field-granular diff of two
  folders by id — the backup-vs-live audits and the migration verification
  without the hand-greps; 2.3.0/15), and the headers on every command
  (`tools: X, engine: Y` + `storage: <path>`; in `--json` they ride stderr so
  the stdout stays parseable — the mixed-folder and jar-vs-engine confusions
  from the release logs both died; 2.3.0/11).
- **`schema-diff` / `migrate`** — carried two release bumps (2.2.0 → 2.2.1 →
  the dev version) in the CI; the AGELIFE lifecycle script drives them
  end-to-end.
- **MODEL.yaml is maintained by the engine itself** — the class inventory at
  create, the refresh at every open; describe reads it; the agents read it.

## What surprised us

- **The lock file ≠ the held lock.** After an unclean death the file persists
  and says nothing about a live process — name the holder with
  `fuser`/`/proc/PID/cmdline` before deciding anything.
- **The naive `ls ~/.m2` lies about the artifacts** — the fresh
  `-Dmaven.repo.local` stranger test is the only truth (the release-pipeline
  lesson).
- **The inspection's blind spots** (2.3.0/08 E12, honestly documented): a
  class's data directory gone → OK with the records 0 and the indexEntries N;
  the lock-free inspection of a live folder can miss the in-flight state.

**The interactive session landed** (2.3.0/14 DBSHELL + 2.3.0/25 SHELLQL): `xdstorage shell
[<folder>] [--write]` — one open storage, one session: open/close/status, classes/schema
off MODEL.yaml, the `use <Class>` context with the bare `f`/`g`/`c`, the where-language
(`= != < > <= >= ~`, the AND, the honest seek/full-scan plan), verify/backup in-session,
edit behind `--write`. The «scriptable but not interactive» gap is closed; the one-shot
commands stay for the pipelines. **The full guide: [SHELL-GUIDE](SHELL-GUIDE.md).**

## What is missing — THE TASKS (filed: tasks/2.3.0/11)

1. **The storage path in every output** — the tools never print WHERE the
   folder is; an agent running three bases in parallel loses track. Ask: the
   header line `storage: <absolute path>` on every command (or
   `--print-path`).
2. **`migrate --dry-run`** — the plan of the structure changes without the
   writes; the release pipelines rehearse the bump on a copy today, by hand.
3. **The inspect parity summary** — `inspect --json` already carries the
   counts and the indexEntries; ask: the derived `parity: ok|MISMATCH` field
   comparing the record counts to the index-entry counts per class (the TME9
   class of the failure would self-report).
4. **The tools' jar version in the output header** — the pipeline logs showed
   the mixed-version confusion once; one line `tools: x.y.z, engine: x.y.z`
   kills it.

## The recipes

**The parity check** (the agent flow, verified dozens of times):
`inspect --json` → parse the counts per class → compare to the application's
own accounting → any mismatch = the search-index hole until proven otherwise.

**The pre-release rehearsal**: copy the folder → `migrate` on the copy →
`verify` → `inspect` → the application opens the copy and runs its suite. The
never-seen-red pipeline proves the wiring, not the catch — break a recipe
once deliberately (the AGELIFEPROOF task 04).

**The damaged-folder triage order**: `verify` (the exit + the reason) →
`inspect --json` (the counts vs the indexEntries) → the application-level
probe (the search answers vs the record counts). The three layers disagree =
the finding.
