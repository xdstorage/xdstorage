---
name: xdstorage-app-developer
description: Writing applications on the XdStorage embedded object store (the YAML-on-disk Java engine) — the model definition, the transaction/service patterns, the CLI+GUI twins, the verification discipline. Use whenever building, reviewing or debugging an application that stores data in XdStorage, or when the user asks for an app/skill using xdstorage.
---

# XdStorage application developer

The distilled craft from three real applications (the task manager — 147 real
tasks, the task board, the solar-system universe — 560 records, 13 classes,
a 3D viewer). The reference documents live in the repo: `docs/EXPERIENCE-APPS.md`
(the service patterns), `docs/EXPERIENCE-MODEL.md` (the model contracts),
`docs/EXPERIENCE-DIRECT.md` (the raw folder), `docs/EXPERIENCE-TOOLS.md` (the
operations CLI), `docs/MODEL-GUIDE.md` (the deep contracts), `docs/SEARCH-GUIDE.md`
(the search semantics).

## The stack facts (the non-negotiables)

- The embedded store: one folder = one database; the data = human-readable
  YAML fragments (`data/<Class>/<Class>-<n>.yaml`); no server, no daemon.
- The Java 17+ facade: `XdStorageProvider.newOrGetFileStorage(name, path,
  fragmentSize, format, config)` → `IXdFileStorage`; every operation inside a
  transaction bound to the calling thread.
- The exception surface: the CRUD = checked `XdStorageException`; commit/
  rollback = UNCHECKED `XdStorageRuntimeException`; the collections never null.
- The wrappers: generated at BUILD time (the codegen maven plugin) or compiled
  at runtime; **any annotation change requires `clean`** — the stale wrappers
  silently keep the old behavior.

## The model checklist (before the first save)

1. Top-level class, a no-arg constructor, a getter AND a setter for every
   field including the id (a getter without a setter = the silent drop).
2. `@XdStorageObjectPolicy(StoreAsClassObjects)` — the default is EMBEDDED;
   the top-level entity without the policy disappears as a class.
3. `@XdStorageObjectId` on a `Long`/`Integer`/`String` id.
4. `@XdStorageObjectSearchIndex` is **repeatable** (IDXREPT 2.3.0/23): several
   indexes per class, an independent primary lookup each; per index the
   dominant equality field FIRST in `indexFieldNames`; everything else
   filters client-side.
5. The relations: `@XdStorageAutoSave` on the parent's collection AND
   `@XdStorageParentObject` on the child's back-reference — both, or the
   relation does not exist (no cascade, no vetoes).
6. The enums = the immutable name-strings (the rename breaks the stored
   values); `java.time` limited to Instant/LocalDate/LocalDateTime/Duration.
7. The primary-field choice stays the design decision per index: the FIRST
   `indexFieldNames` entry is the B+tree seek; the rest filters client-side.

## The write patterns

**Create-or-link** (one transaction, both sides):
```java
child.setParent(parent);
parent.getChildren().add(child);
storage.update(parent, tx);   // the cascade upserts: id null → insert, id set → update
```
**The rules**: `save` = the new records only (the existing refuses «is
exists»); `update` = the existing; the removed child = remove from the
collection → update(parent) → delete(child); **the parent object is filled by
the APPLICATION** — the engine never sets the back-reference; a child may be
saved standalone (the null back-ref is legal) and linked later across
transactions.

**The reads**: every load in-transaction; the read-only operations roll back
in `finally`; the lazy getters fire on the CALLING THREAD's bound transaction
(the tx-free access = an internal NPE today — never call them outside);
the collection elements = the reference shells — hydrate by
`storage.load(ref, tx)` (in place) or `load(Class, id, tx)` (a new instance).

**The refusals before the first write**: the lookups that may reject happen
first; the rejection rolls back and throws before anything persists.

## The application architecture (the verified shape)

- One service class per domain: one operation = one transaction with an
  explicit timeout; the tx-scoped consumers for the lazy walks
  (`lazyStar(name, consumer)`); the fields copied out before the commit.
- A tiny query-constructor helper: one place builds the `XdStorageSearchQuery`
  (the operator/index-name pairing auditable; validate the index names — an
  undeclared one answers silently empty).
- The rankings without a second index: load all + sort in the service.
- The CLI + the GUI twins share the service; the CLI verifies what the GUI
  shows.
- The bulk seeding: the `batch FILE` command pattern (one process, the
  |-delimited catalog) — not N JVM starts.
- The paths: ABSOLUTE always; the loud «creating a new one» when the folder
  is absent; the population scripts refuse an existing base (the name indexes
  are non-unique — a re-run duplicates silently).
- `logback.xml` in the FIRST commit (the codegen DEBUG flood otherwise).
- The parity anchor: `xdstorage-tools inspect --json` from day one — the
  application's accounting vs the disk counts.

## The verification discipline

- The round-trip pins on a @TempDir base: save → reopen → assert (the model
  contract never trusts the happy path).
- The cascade pin: the child joins the collection + update(parent) → the
  reopen sees the child through the lazy getter.
- The cross-transaction pin: the child alone in tx A, the parent alone in tx
  B, linked in tx C, the lazy serves in tx D.
- The suite green on the real engine (not the mocks) — the engine's search
  and FK machinery is where the real bugs lived (TME9, E1).

## The artifact rule (the closed set)

The project publishes EXACTLY THREE artifacts: the engine (`xdstorage`), the tools CLI
(`xdstorage-tools`), the codegen plugin (`xdstorage-codegen-maven-plugin`). Every new
capability = a new VERB/COMMAND/ENTRY inside one of them (`shell`, `sidecar`, `mcp` —
all landed as the tools verbs). A new maven module/jar = the owner's explicit
architectural decision, never a developer's convenience.

## The GUI patterns (the search bar, the read card, the desktop discipline)

Landed 2026-12/11 in both example apps (QUERYLANG/TASKCARD, suite 238+267):

- **The query grammar, ONE parser — two consumers**: a `TaskQuery`-style class
  (`is:open|done`, `status:NAME`, `label:NAME`, `project:NAME`, `priority:N`,
  the bare words = the every-word text search, `-` excludes, the quoted values,
  the empty = match-all) serves `list --query` AND the GUI search bar. The
  trick that keeps both honest: **the parsed query OWNS the words** — the
  storage filter runs WITHOUT the text, the grammar narrows the sorted answer
  after; otherwise the raw `is:open label:x` string pollutes the text search.
- **The quiet fallback**: a text the grammar cannot parse = the plain text
  search of old — never an error dialog in the middle of typing. The CLI is
  the opposite: the unknown key = a LOUD usage error naming the valid keys.
- **The totals speak the query**: a page/envelope counts what the QUERY left,
  not what the storage returned.
- **The read card**: opening a record shows the markdown-shaped READ view
  (the code badge, the colored chips, the Summary and the Acceptance split
  out of the description, the provenance footer); Edit stays one button
  inside. The sections hide when absent. The styling helpers widen to the
  package — zero copy-paste between the card and the form.
- **GUI-first**: the owner-facing features land in the WINDOW, not CLI-only;
  demo the GUI to the owner.

### Driving and rendering the GUI (the live traps, 2026-12/11)

- Never Robot-type or click into a VISIBLE window while the owner is at the
  machine — the focus race is lost to the human, and the keystrokes land in
  THEIR windows. Drive the real panels headlessly through the package-private
  hooks (`search(...)`, `openSelected()`) in the pins; render offscreen for
  the visual proof.
- The offscreen Swing render: put the component in a `JWindow`,
  `pack()`, `setLocation(-4000,-4000)`, `printAll` into a BufferedImage.
  `printAll` on a PARENTLESS component does NOT lay out nested containers —
  the FlowLayout children stay 0×0; `doLayout()` lays out only the DIRECT
  children — call `validate()` for the recursion.
- A wrapping `JTextArea`'s preferred size OSCILLATES after the first layout
  (258→604 observed) — wrap it in a `JScrollPane` (the TaskForm pattern) and
  size the buffer from the PRE-layout preference.
- `pkill -f` / a keyword pattern matches YOUR OWN shell's cmdline (bitten THREE times —
  even `[.]` classes fail when the script TEXT contains the real words of the launch
  line). The definitive discipline: sweep `/proc/*/` and require `/proc/PID/comm == java`
  BEFORE the cmdline glob — `comm` never lies about the process kind.
- `nohup … &` launch: the follow-up statements must chain with `;` — an
  `&&` chain after `&` dies with the harness process group and kills the
  freshly launched child.
- One writer: the GUI holds the exclusive lock; the write window = kill the
  holder BY PID (read `/proc/PID/cmdline` first) → the CLI writes → relaunch.

## The known engine gaps (filed, the workarounds above)

The tx-free lazy NPE (Q9), the undeclared-index silent empty (F-B), the
multi-index limit (Q1/Q2), no unique-index flag (Q10), no IS NULL criterion
(Q3), the enum ranges refused (2.3.0/01). The details + the statuses:
`docs/tasks/2.3.0/12-app-developer-asks.md`.

## The JRE guarantee for the apps built on the engine (2026-12-20, task 66)

An application artifact runs on a bare JRE (no javac, no `./gencode`) when the wrappers
generate at BUILD time. The three steps (verified end-to-end on the 2.3.0 tree:
42 wrappers inside the consumer jar, a 65 MB jlink image, the demo OK from a read-only
working directory and a read-only root):

1. `xdstorage-codegen-maven-plugin` (`generate-wrappers`, process-classes) — the version =
   the engine's version; it scans the app's classes AND the compile classpath. Gradle =
   the CLI: `java -jar xdstorage-tools-<ver>.jar generate-wrappers --release 8 --output
   <classes> <classes> <jars...>`.
2. The runtime without `jdk.compiler`: a vendor JRE or the jlink image
   (`java.base,java.logging,java.management,java.naming,java.transaction.xa,java.xml,java.sql,jdk.unsupported`
   + whatever your backend needs).
3. Plain `java -cp` — the working directory may be read-only; the missing-wrapper refusal
   on a JRE names the fix in its message.

The verification vehicle to reuse: `examples/quickstart/run-on-jre.sh` (build → jlink →
the read-only runs). The details: docs/EMBEDDING.md § Running on a JRE; the operator
recipe: docs/DEPLOYMENT.md § 2.1.
