---
name: mcp-server-designer
description: "Designing and maintaining MCP server tools and surfaces for AI-agent knowledge bases. Use when building an MCP server, adding tools to an existing server, designing the discovery/handshake surfaces, structuring the schema contract, or auditing the existing tool surfaces for drift and model-agnosticism. Covers: the schema-as-contract discipline, the honest refusal doctrine, the essentials-first handshake, the drift pins in both directions, the build-chain traps (AOT wrappers, shade classpath), the relay/seat discipline, and the model-agnostic principle — distilled from a live two-stream development session where every rule was earned by a bug."
---

# MCP Server Designer — the methodology for tools that agents actually use

*Distilled from a live two-stream session (2026-12-30/31) where a knowledge-base
MCP server gained: the schema-drift pin, the capability visibility, the birth
ask, the essentials-first handshake, the bridge parity, the block-hole
recycling, the import paragraph-loss fix, and the task hydration. Every rule
below was earned by a bug that bit in production.*

## 1. The schema IS the contract

The tool schema = the interface the client sees. The handler = the code that
runs. **These must agree exactly** — any gap = the silent failure.

### The two drift directions

| direction | the shape | the symptom |
|---|---|---|
| schema ⊉ handler | the schema misses a parameter the handler reads | the strict clients slice the param off → the handler sees null → the silent no-op |
| handler ⊉ schema | the schema declares a parameter the handler never reads | the caller's value silently discarded — the phantom parameter, the no-op promise |

Both directions are silent. Both need a pin. The pin reads BOTH sides from the
SOURCE (never the compiled classes — they lag the working tree and mask the
drift). The pin must be proven red on the broken state before it counts.

### The plain-name rule

**No decorations on schema property names.** The trailing `?` («this is
optional»), the Hungarian prefixes, the conventions — all of them get echoed
VERBATIM by strict MCP clients. The handler reads the plain name, receives the
decorated one → the silent param drop. The optionality lives in the required
array's absence, not in the property name.

### The one-line factory fix

The schema factory strips decorations at the emission point. One fix heals
every tool at once. But the drift pin normalises the same way — otherwise the
pin and the factory disagree and the drift comes back.

## 2. The honest refusal doctrine

Every refusal names:
1. **The cause** — what exactly went wrong (the trust gate names the declared
   set; the FTS disable names the config knob)
2. **The alternative** — what the caller should do instead (use the record
   queries; retry when the seat is free; re-enable + rebuild)
3. **Never a silent zero** — the empty answer carries a hint; the hint points
   somewhere actionable

The refusals are not error handling — they are **teaching moments**. A refusal
that says «wrong parameter» teaches nothing. A refusal that says «the handler
reads [title, type] but the schema carries [slug, description, body, labels,
author]» generates its own fix.

**The refusal documented = the debt repaid.** Every honest refusal that the
agent hit → a task with the refusal text quoted → the fix with the pin → the
incident can never recur silently.

## 3. The essentials-first handshake

The connection-time instructions (the MCP `initialize` render) follow a strict
order:

```
1. THIS BASE: <the declared purpose>     ← WHAT this base is
2. THE PROTOCOL: <the state model>       ← how to coordinate
3. THE 3-STEP CYCLE: <the read map>      ← how to work
4. STRUCTURE: <the classes with counts>  ← what's stored
5. HOW TO SEARCH / READ / WRITE          ← the details
6. TRAPS / PURPOSE / COLLAB / MODELS     ← the depth
```

**The first 500 characters carry the critical orientation.** Any model —
including a small local one — reading the first paragraph knows: what this
base is, how to read, how to write, how to coordinate. The detailed sections
follow for the capable models.

**The models section** names every jar model class with its in-base state
(the record count) and the one-line capability — the undeclared classes are
NOT hidden: the agent sees the full capability set and the declare hint.

## 4. The drift pins (both directions)

Two pins guard the schema contract:

### Pin 1 — the superset direction
Every parameter the handler reads must be declared in the schema. The scan:
the dispatch case blocks + the brace-counted handler bodies, extracting the
get/getOrDefault/require calls. The declared side parsed from the same source.

### Pin 2 — the phantom direction
Every parameter declared in the schema must actually be read by the dispatch
or the handler. The declared-but-never-read = the silent no-op promise.

### The pin conventions
- Both sides parse the SOURCE (the compiled classes lag the working tree and
  mask the drift — the red-before caught the pin's own first draft reading
  through the compiled classes)
- The red-before: run the pin on the BROKEN state first — it must be red
  naming the drift loudly, or the pin proves nothing
- The coverage guard: every tool with a lock-guard pattern = a table row;
  a new write tool without a row = red, not a silent skip

## 5. The birth ask (the declarative contract)

Every base must declare its purpose **at the birth**, not after:

- The first write accepts `purpose=` — the purpose lands as the project
  description
- Without it: the project births with the loud not-declared marker, and the
  write answer carries `base_purpose_hint` (the recipe)
- The base-init flow: the purpose REQUIRED (the honest refusal without it),
  the standard guides created at the birth
- The declared purpose rides EVERY surface: the handshake, /health, the api
  map — the absence warns loudly on each

**The principle:** the base = an entity with an identity. An identity card
(the purpose) is not optional metadata — it is the first question an agent
asks: «what am I dealing with?»

## 6. The relay and the seat discipline

One writer (the seat). All other sessions mount read-only and RELAY their
writes through the seat's generic write route.

**The relay rules:**
- The write is NEVER executed locally on a non-seat mount
- The dead seat = the honest refusal («NOT executed; retry when the seat
  holder is free») — no false promise, no silent loss
- The relay passes ALL parameters (the bridge parity — a param dropped by
  the relay = the same silent loss as the schema drift)
- The read-relay freshness: the relayed reads see the seat's state, not the
  local mount's snapshot

**The parity rule:** every route the relay targets must carry the SAME
semantics as the local dispatch. A relay to a route that doesn't know about
a parameter = the silent param drop at the relay level.

## 7. The build-chain traps

### The AOT wrapper regeneration
The wrappers generate at `prepare-package` — the test cycle after adding a
model field runs against the STALE wrapper without the new field's override.
The wrapper-side writes are LOST at the persist (the two-copies mechanism).
**After any model field change: `mvn package` BEFORE the tests.**

### The shade classpath
The shaded tools jar embeds the engine from `.m2` — the engine fixes made in
the working tree are invisible in the deployed jar until `mvn install` (the
engine) → `mvn package` (the tools). The deploy script assembles from the
tools jar — which carries whatever engine version .m2 held at package time.
**After any engine change: install → package → deploy.**

### The lazy cascade resolves inside the open block
A record loaded, then `shutdown()`, then `getParagraphs()` = the lazy load
hits the closed storage. Extract the data BEFORE the shutdown.

## 8. The model-agnostic principle

Every surface must work for ANY model the owner connects — GLM, Claude,
GPT, Qwen, a small local model, a model without Russian, a model with 4K
context.

**The concrete rules:**
- The handshake essentials in the first 500 chars (the small-model budget)
- The tool descriptions carry the usage (the schema = the contract for the
  schema-strict clients; the description = the contract for the others)
- The error messages name the cause in plain language (no jargon-only)
- The multi-step protocols documented in the collab-protocol (the model
  follows the documented sequence, not intuition)
- The Russian content = the data, the structural metadata = English
- The test models exercise the CONTRACT, not the specific model's behaviour

## 9. The anti-patterns (earned by incidents)

| anti-pattern | the incident | the fix |
|---|---|---|
| schema `?` decorations | every optional param dropped by strict clients | the plain names |
| the pin read through compiled classes | the drift masked | both sides from SOURCE |
| the post-open descriptor refresh | the sibling class lost at the first save | declareModelClasses at the config |
| the relay to the raw /query | the hydration + the board silently lost | the parity route /tasks |
| the shim competing with the engine allocator | the KB-era floor + the block collision = the exhaust | the head-scan rewind in rescanAfterCollisions |
| the canary records to declare classes | they pollute the base forever | declareModelClasses at the config |
| the canary records to test the search | they pollute the FTS forever | the explicit-class test models |
| the trust gate on the undeclared class | the units-of-records class invisible everywhere | declareModelClasses at the config |
| the blind regex replace | the gate silently missed (the other block's comment) | the grep verification before the commit |
| the supervisor logs truncated on restart | the crash-loop evidence erased | the append redirects |
| the kill without the thread dump | the root cause stayed open | the watchdog dump before the kill |

## 10. The one-page summary

**DO:**
- The schema = the contract: the plain names, both directions pinned
- The essentials in the first 500 chars of the handshake
- Every refusal names the cause + the alternative
- The capability visibility at the first contact (what exists, what's declared)
- The birth ask: the purpose required at the creation
- The drift pins proven red on the broken state
- The relay parity: every route carries the same semantics as the local dispatch
- The model-agnostic surfaces: the essentials for the small, the depth for the capable

**DON'T:**
- Decorate the schema property names
- Read the declared side through the compiled classes
- Trust the lazy materialization in the test assertions
- Let the shim compete with the engine allocator
- Truncate the supervisor logs on restart
- Kill without the thread dump
- Build the discovery that only works for one model
- Hide the limits — the honest floor breeds trust, the false ceiling breeds the
  incident report

---

*Every rule in this skill was earned by a bug that bit in a live session on
2026-12-30/31. The commits: 3cea6893, 994881e1, 45a92360, 8bd4f109, 331f3225,
6c8c9dcc, 41a1ad5a, d3e857e5, 227c93c0, 25d7adec, e5e505a9, 5f985559. The
pins: XdMcpSchemaDriftPinTest, XdParagraphHashPinTest, XdBaseInitPinTest,
XdStorageBlockHoleReusePinTest, XdStorageImportRoundTripPinTest,
XdStorageLazyReferenceChildrenPinTest.*
