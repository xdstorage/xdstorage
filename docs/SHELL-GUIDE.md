# The XdStorage Shell — the interactive session over one open storage

`xdstorage shell [<folder>] [--write]` — one session over ONE open storage: open, look
around, query, edit, back up. The sqlite3-cli analog of the XdStorage world. It lives in
the `xdstorage-tools` jar (a verb beside `inspect`/`describe`), speaks to the engine's
public API only, and is **read-only by default** — the write path (`edit`) stays locked
behind `--write`, goes through the engine, and supports the scalar fields only.

Two audiences, one document:

- **The owner with a base** — § Starting, § The session, § The where-language, § The
  records, § Editing. Everything works from the terminal, no Java written.
- **The agents** — § The agent contract: the pipe sessions, the exit codes, the plan line
  to parse, the honest refusals. The same commands, scripted.

---

## Starting

```bash
# the shaded tools jar + the application's entity classes on the classpath
java -cp xdstorage-tools.jar:<app-classes> io.github.xdstorage.tools.XdToolsCli shell <folder>

# or the classes directory of a built application (the examples' shape):
java -cp tools/xdstorage-tools/target/classes:examples/task-manager/target/classes:$(cat examples/task-manager/target/cp.txt) \
     io.github.xdstorage.tools.XdToolsCli shell examples/task-manager/storage
```

**The classpath contract:** `classes`, `schema`, `status`, `verify` work off MODEL.yaml
alone — no application classes needed. `find`, `get`, `count`, `export`, `edit` need the
ENTITY CLASSES on the classpath (the same contract as `rebuild-index`); without them the
shell refuses loudly, naming the contract. Without a MODEL.yaml (a foreign or a fresh
folder) only the folder-level commands answer, and the shell says so.

`--write` unlocks `edit`. Without it the shell physically cannot write — the boundary
«the hands read, the engine writes» is the tool itself, not a convention.

## The session

| command | short | what it does |
|---|---|---|
| `open <folder>` | | opens (closes the previous first); reads MODEL.yaml |
| `close` | | shuts the storage down |
| `status` | | the folder, the engine version, the write mode, the session count |
| `classes` | | the classes of the base (off MODEL.yaml) |
| `schema <Class>` | | the fields, the types, the roles, the declared indexes |
| `use <Class>` | | **the session context** — see below |
| `find [Class] <predicates>` | `f` | the query — see the where-language |
| `get [Class] <id>` | `g` | one record by id, printed field by field |
| `count [Class] [<predicates>]` | `c` | the matching count (no predicates = match-all) |
| `export <Class>` | | every record, printed in the record form |
| `ft <terms...> [--and] [--index=<fts-index>]` | | **the full-text search (47 FTS)** over the context class's `@XdStorageFullTextSearchField` fields — the ranked KNOWLEDGE CARDS: `id=… [slug] слово(N)… tags=[…]` + the `›`-quoted matched sentences (the cap 5); the RU/EN stemming (the inflections share the root), the OR default, `--and` = every word must match; `--index=` = the FTS-index scope (the annotation's `index` attribute) — a hit stays only when the document matches in a field of that index, unknown name = empty |
| `fts-status` | | the context class's index state: `BUILT/MISSING fields=[…] documents=N` |
| `docs [n]` | | **THE KB VIEW (60)** — the n newest documents: `id slug — description…` |
| `doc <slug>` (или id) | | **THE DEEP READ** — the record + the paragraphs printed readable (`¶ title:` + the body lines) |
| `labels [min]` | | the orientation map: the label counts of the documents |
| `note <slug> "<descr>" "<body>" [tags,csv]` | | **the KB writes — `--write` only**: creates the document (the body = paragraphs[0], the FTS embeds); the auto-id collision on the migrated bases self-heals by the KB-era jump (id ≥ 2000, the kb-playbook convention) |
| `append <slug> <text...>` | | the semantic append — lands at the end of the last paragraph (`--write` only) |
| `link <from> <to> [toKind] [kind]` | | saves ONE graph edge (the defaults DOC + RELATES_TO; `--write` only) |
| `accept <slug> <criteria...>` / `accept <slug> <i> done\|undone` | | the acceptance checklist: the add appends, the toggle flips one; the answer echoes the whole checklist (`--write` only) |
| `verify` | | the folder integrity walk (the same as the tools' `verify`) |
| `backup <dest>` | | the quiesced self-contained copy (the same as `backupTo`) |
| `edit [Class] <id> <field>=<value>` | | **the write path** — `--write` only, the scalar fields |
| `history` | | the lines typed so far |
| `help`, `quit` (`exit`, the EOF) | | |

**The context.** `use Task` resolves the class once (the simple name, case-insensitive,
or the full FQCN; an ambiguous simple name = the candidates listed) — and `f status=DONE`,
`g 1`, `c status!=DONE`, `edit 3 priority=1` work bare. `use` alone prints the context;
`use off` clears it. An explicit class on ONE command overrides the context without
changing it.

## The where-language

```
f [<Class>] <predicate> [<predicate>…]      — the AND of all the predicates
c [Class] [<predicate>…]
```

| operator | meaning | example |
|---|---|---|
| `=` | equals (the enum by name, the number, the ISO date, the string) | `status=DONE` |
| `!=` | not equals | `status!=DRAFT` |
| `<` `>` `<=` `>=` | the ordering (the numbers, the dates) | `priority<=2` · `dueDate>2026-01-01` |
| `~` | the case-insensitive contains (any field) | `title~board` |

The predicates join by **AND** (the whitespace between them). A predicate without a known
operator = the usage error listing the ops. A field that does not exist on the class =
the refusal naming the class. An ordering (`< > <= >=`) on a non-comparable field (a
reference, a collection) = refused.

**The plan is printed, always, and it is honest:**

- `plan: seek by_status (status=DONE) + 1 client-side filter(s)` — the first `=` whose
  field is the FIRST field of a declared index went through that index's B-tree; the
  rest filtered in memory;
- `plan: FULL SCAN of the class — no predicate sits on a declared index's first field
  (2 client-side filter(s))` — no predicate was seekable; every record of the class was
  read and filtered.

This is the shell's contract with you: it never pretends an indexed seek happened when
it read the whole class. On the human-scale bases (the sweet spot, 1..10⁵ records) a
full scan is honest and cheap; if you need more, that is what the application's own
indexes and queries are for.

## The records

```
Task id=146
  createdAt = 2026-12-07T21:31:54.649239134
  description = docs/tasks/2.3.0/07-tme-open-index-gap.md
In docs: [2.3.0][TME9] …
  dueDate = null
  links = <2 item(s)>
  parent = Project#3
  priority = 2
  status = DONE
  tagNames = <2 item(s)>
  title = [TME9] The by_status index misses …
  updatedAt = 2026-12-10T09:14:22.100
```

The scalars print as-is (the strings truncate at 160 chars), the collections as counts,
the references as `Class#id`. A field the engine cannot serve in the direct mode prints
`<unreadable: …>` — most often the lazy reference: hydrating it is the APPLICATION's
contract (the shell never hides this from you; see EXPERIENCE-DIRECT § the reference
shells). One unreadable field never aborts the record.

## Editing

```
edit [<Class>] <id> <field>=<value>       — --write only
```

The field must be a scalar (a string, a number, a boolean, an enum by name, a
LocalDate/LocalDateTime). The shell loads the record **through the engine**, sets the
field, and updates **through the engine** — the search indexes, the FK trees and the
journal stay maintained; the raw fragments on disk carry the change (grep them and see).
The references and the collections refuse loudly: their maintenance is the application's
write sequences (GUIDE § foreign keys), not a field assignment.

## The agent contract

The session is scriptable over a pipe — one process, one open storage, many commands:

```bash
printf 'open <folder>\nuse Task\nfind status=DONE\ncount status!=DONE\nquit\n' \
  | java -cp <tools.jar>:<app-classes> io.github.xdstorage.tools.XdToolsCli shell <folder>
```

What to parse and trust:

- **The plan line** — `plan: seek <index> …` or `plan: FULL SCAN …`: the execution
  honesty, stated per query. An agent on a big base should treat FULL SCAN as the cost
  signal it is.
- **The count line** — `N record(s)` after every find/count.
- **The refusals are loud and name the way out**: no storage open, no context, no class
  on the classpath, no declared index for the field (the declared ones listed), the
  unknown field, the unparsable value, the locked edit. Every reply line is plain text;
  the exit codes follow the tools' uniform contract (0 = the clean session, 2 = the
  usage error, 1 = the failure).
- The session survives a bad command — one broken line never kills the process.

The command catalog for the agents (the same table as §2 of [AGENTS-GUIDE](AGENTS-GUIDE.md))
stays the catalog of the ONE-SHOT commands; use the shell when several questions share
one storage — the open is paid once.

## The limitations (deliberate)

- No JOIN, no aggregation, no ORDER BY beyond the index's own order — the shell is for
  the inspection, not the analytics; `export` is the door out.
- The edit = the scalar fields only; the relations go through the application's write
  sequences.
- The REPL is line-based: the command `history` exists, the up-arrow/tab completion is
  the documented follow-up (a terminal library decision, kept out of v1).
- One storage per session; `open` switches by closing the previous.

## The recipes

**The owner's poke-around** (is this base healthy, what is in it):

```
open <folder>
status
classes
schema Task
count Task
f Task status=OPEN priority<=2
get Task <the interesting id>
verify
quit
```

**The agent's check** (the scripted, parseable):

```bash
printf 'open <folder>\ncount Task status=DONE\nfind Task status=OPEN priority>=1\nquit\n' \
  | java -cp <classpath> io.github.xdstorage.tools.XdToolsCli shell <folder>
```
(the shell prints plain text; grep the plan line and the count line — that is the whole
protocol.)

## The references

- [AGENT-ACCESS-GUIDE](AGENT-ACCESS-GUIDE.md) — the sidecar and the MCP surfaces (the same rules, the machine callers);
- [EXPERIENCE-TOOLS](EXPERIENCE-TOOLS.md) — the one-shot commands and the exit contract;
- [AGENTS-GUIDE](AGENTS-GUIDE.md) — the agent tooling catalog (§2) and the trust model;
- [EXPERIENCE-DIRECT](EXPERIENCE-DIRECT.md) — what the raw folder gives and refuses;
- docs/tasks/2.3.0/14 (the shell), docs/tasks/2.3.0/25 (the context + the where-language);
- the application-level query grammar (`is:`/`label:`) lives in the examples — see
  [tasks/2.3.0/12](tasks/2.3.0/12-app-developer-asks.md) for the layering.
