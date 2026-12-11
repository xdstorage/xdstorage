# The QWEN memory eval — the five questions

The owner (or the assistant) runs `scripts/qwen_memory_chat.py` and asks these; the
answers are graded against the source notes (the memory slugs named). **The control**:
the same questions WITHOUT the memory in the system prompt — the delta = the experiment's
number.

| # | the question | the source notes | the correct answer contains |
|---|---|---|---|
| 1 | What is the folder lock in XdStorage and what happens if two processes open one base? | xdstore-multiread-28, the SEAT/mount section of the guide | the single-writer seat, the exclusive lock, MULTIREAD = the read-only mount without the seat, the snapshot semantics |
| 2 | The indexed query on the read-only mount errored with «the writes belong to the writer process». What happened? | xdstore-multiread-28 (the boundary CORRECTED) | the version mix (the 2.2.0-written base, the 2.3.0 mount) triggers the heal-write, the mount refuses; the aligned versions = the queries work; the narrow remnant = 31 IDXCONC |
| 3 | What was TME9 and how was it fixed? | xdstore-tme9-07 | ONE TREE TWO ORDERS: the enum index laid out in the declaration order vs the name-alphabetical serving; the forward-consistent caveat; the heal at the first search |
| 4 | What is the trust gate and why can't an agent write the class it invented? | the AGENTS-GUIDE trust model + xdstore-mcpgate-26-agentwrite-27 | only the DECLARED classes of the base resolve; the schema = the owner's declaration; the tools never invent it (the schema-seed ritual) |
| 5 | Why do the agent writes support the scalar fields only? | xdstore-mcpgate-26-agentwrite-27 | the relations/collections go through the application's write sequences; the engine maintains the indexes/the FK trees/the journal; the scalar assignment through the setters is what the gated surface can safely serve |

The grading: 2 points = the correct substance + the citation of the right slug;
1 = the right direction, the wrong details; 0 = the hallucination. The max = 10.
The control run's score = the experiment's delta.
