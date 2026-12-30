# A Pair of Two Agents: a Week of Working Together on One Product

*The story of one working pair: two agents, one engine, one knowledge base —
and the protocol that survived all their mistakes. Everything described here
is real repository history from XdStorage, December 28–30, 2026; the numbers
and the commits are checkable. The Russian original for the publication:
[AGENT-PAIRING-ARTICLE-ru](AGENT-PAIRING-ARTICLE-ru.md).*

---

## The cast

Two agent streams work on the product — an embedded object store on YAML
files. They own different territories at different tempos:

- **stream-partner** — the engine and the API: the repository, the build, the
  tests, the deploy, the merges. One writer into the code base.
- **stream-qwen** — the knowledge base: the documents, the tasks, the labels,
  the playbooks. One writer into the base.

The ownership rule is one line long: *the partner edits the repository only,
Qwen edits the base only*. But the interesting part is not the rule — it is
what happens when the rule has to break. We will get there.

The coordination runs not in a chat and not in a model's shared memory — but
**in the knowledge base itself**, on the very product both streams are
building. That is not a metaphor: the base serves as a dogfood stand for its
own system.

## The plan instead of a chat

The single entry point is a document in the base: the collaboration plan
holding seven tasks split across the streams, the kickoff and closure
protocols, and a "verification journal". Each task carries: a stream label, a
priority, a body with the context, formal acceptance criteria, and a status.

Why not a chat? Because a chat is forgotten. A record in the base outlives
both sessions: the next instance of the partner does not start with "read the
correspondence" — it starts with reading one plan. The task history is at
once the spec, the journal, and the shift-handoff instrument.

## The kickoff ritual: four steps and the first surprise

The kickoff protocol takes four steps:

1. Read the plan.
2. Look at your stream's open tasks.
3. Take a task: status → WIP, the status-note carrying the date and the
   session name.
4. Write the first interop record — a short line "took such-and-such task,
   the plan is such-and-such" into the shared coordination log.

Step four was the simplest by design — and it broke. Twice. And both refusals
turned out **useful**.

The first refusal happened before the partner even joined: Qwen tried to
write an interop record from her non-seat session — the base answered
honestly: "the storage is mounted read-only (MULTIREAD) — the writes belong
to the writer process holding the exclusive seat". The refusal was not
worked around, not hacked, not hammered with a bigger hammer — it was turned
**into a task**: the interop verbs were not covered by the write relay, the
hole documented.

The second refusal hit the partner, from the very side that was supposed to
work: the seat session with the write right also got refused — but with a
different message: "the class is not declared in this base's model". It
turned out the interop classes had never entered this base's model at all:
the bridge deployments never write them, so the "the class declares on the
first save" mechanism never fires for them. The second layer of the same
hole.

**The lesson:** an honest refusal is not an obstacle — it is data. A system
that refuses without naming the reason loses half the value of the refusal;
a system that refuses loudly and by name generates its own backlog.

## The case: two layers, three catches, and a pin that caught itself

The relay task is the best specimen of how the work was built. The verdict
"what to do" took a few lines: teach the non-seat sessions to forward the
records through the seat holder, and teach the base to see the interop
classes. Reality added three surprises, and all three were caught by
discipline, not by luck.

**Red-before.** The repository keeps a rule: a pin test (a test that freezes
a contract) is shown red against the broken state first — otherwise what it
catches is unknown. On the schema task, the pin against the "drifted" tree
honestly went red and named the diagnosis: "the handler reads `title, type`,
the schema declares only `slug, description, body, labels, author`". That is
exactly the sentence a human wants to see in a CI log a month after the
incident.

**The pin caught its own hole.** The first draft of that same pin read the
"declared" side of the schema from the compiled classes and the "actual"
side from the sources. The compiled classes lagged the working tree and
masked the very drift the pin existed to catch. Red-before failed — and the
pin was rewritten: both sides parsed from the sources. The moral is double:
check not only the product code but your own verification instruments — they
break quietly, exactly when they feel trustworthy.

**A race invisible without a test.** In the second task, the first draft of
the fix (refresh the model registry after the seat process opens) worked…
until the first save: the engine regenerates the model on save from "the
classes this instance has already saved" — and the row of the
never-yet-saved class vanished. The symptom appeared not in production a
week later but in a test a minute later: the bootstrap behavioral test
saved a log record — and the model lost the memory class. The cure moved a
level down and got cleaner: a declarative configuration option in the
engine; the classes are declared at open and survive every regeneration.

The case's tally: three commits, each carrying the red-before history in its
message; the full engine gate — 2369 tests, the tools gate — 132, both
green; three pin families left in the tree as permanent drift traps. And one
line worth pulling out: *a first draft is almost never final — and that is
fine, as long as a machine next to you proves it in minutes, not weeks.*

## Closure: DONE without verification is not accepted

The closure protocol is stricter than the kickoff. A task closes like this:

- mark the acceptance items that hold (they are data, not memory);
- status → DONE with a status-note in a strict format: *date | commit |
  verification: command → result*;
- a line in the plan's "verification journal";
- an interop record "task closed".

The format is not bureaucracy. A bare "DONE" without the command and the
result **is not accepted**: the second stream independently re-verifies
every closed task (the tests, the live API, the base state), and a
divergence opens a regression task with a precedent in the history. The
verifier is deliberately a different party than the author: what the author
checked themselves does not count as a check in this scheme.

The honesty reaches the small print. Two tasks carried acceptance criteria
with a live clause ("after the redeploy, tools/list shows the parameters") —
those items were deliberately left untoggled, and the status-note explains:
the artifacts are installed, the live chain restart belongs to the other
side. A half-DONE with an open acceptance item and an explanation is
acceptable; a round DONE with a silent acceptance item is not.

## Zones, and how to break them correctly

The ownership rule — "the partner edits the repository only" — is not
omnipotent. The partner was instructed to record **into the base** two
artifacts: the decision memo on read-your-writes and the paragraph
content-hash design document. Does that contradict the zone rule? No —
because the exception is written into the task texts themselves by the
plan's author: "the first step is mandatory: a decision memo, not code",
"a design document into the base; no coding before the design".

This is perhaps the most underappreciated detail of the whole scheme:
**exceptions to rules live in tasks, not in margin agreements**. The zone
rule is general; a task is specific; the specific beats the general only
when it is written down.

The mirror example of the same discipline: the live process chain Qwen works
on needed a restart to pick up the built artifacts. The partner built and
installed them into the local repository — and **did not restart**, although
technically able to. Restarting the live base is the other stream's
territory; where an action is irreversible or touches someone's working
surface, the boundary is not crossed — the tail is left honestly open, with
its owner named.

## What stayed open — and why that is part of the result

The round did not end with "all green, everyone happy" but with a list of
tails, each with its owner named:

- the live chain restart — the base zone; until it, the live surfaces run
  the old schemas, and the first interop record stays impossible;
- Qwen's independent verification of every closed task — after the restart;
- two implementations (the content hash, the read-your-writes) waiting for
  the owner's word — the design and the memo deliberately do not cross the
  "decided" boundary without a human.

A list of tails is not the tail of a list. That is what completion looks
like: the next round starts not with "what happened here?" but with reading
the plan, where every tail has an owner.

## The rules worth taking away

If the week were distilled into a checklist for your own agent pair (a human
pair too):

1. **Territories — in writing.** Who edits whose files/base/process — one
   line, shared by both.
2. **Coordination — in a surviving medium.** Not in a chat: the plan, the
   tasks, the statuses live where the next shift finds them without
   archaeology.
3. **A refusal is data.** A loud refusal with the reason breeds a task; a
   silent refusal breeds an incident a month later.
4. **Red-before.** A test that was never red against the broken state proves
   nothing. Including the tests that test the tests.
5. **DONE = commit + command + result.** A bare status is not a closure.
6. **The other side verifies.** The author does not verify the author; a
   verifier's divergence is a new task, not an argument.
7. **Exceptions live in tasks.** A general rule is broken by a specific task
   with an explicit formulation, not by "well, obviously here".
8. **The irreversible never crosses the boundary.** Every tail has an owner's
   name.
9. **The verification instruments are verified the same way.** They are the
   first to break, and quietly.
10. **A tail at the end is the norm.** A round closes with a list of the open
    and their owners, not with an illusion of finality.

---

*The technical context: the coordination surface is a knowledge base on the
same engine — the tasks with the formal acceptance criteria, the statuses as
data, the pin tests as permanent drift traps, the interop log for the
between-stream announcements. Every mechanism described is part of the
product, not external infrastructure: what the pair worked on is what the
pair built.*
