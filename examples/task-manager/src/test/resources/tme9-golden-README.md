# Golden folder: an enum search index written before the TME9 fix

`tme9-golden/` is a data folder of this application whose `by_status` index was built by an
engine **without** the fix of [docs/tasks/2.3.0/07](../../../../docs/tasks/2.3.0/07-tme-open-index-gap.md)
— the layout every folder carries that the pre-fix engine wrote with an enum search index. The
real folder the finding was made on is one of them; this is its synthetic twin.

Generated on 2026-12-07 by this application's classes over the pre-fix engine (the application
jar's classes with the `io/github/xdstorage` classes of an engine build that predates the fix),
with the batch history of the finding — one process per batch, `add --input` arrays of
`{title, status}` and nothing else:

| Batch | Tasks | Statuses | Ids |
|---|---|---|---|
| 1 | 56 | DONE | 1–56 |
| 2 | 3 | DONE | 101–103 |
| 3 | 82 | DONE, 2 OPEN | 201–282; OPEN at offsets 8 and 19 → 209, 220 |
| 4 | 6 | DONE, 3 OPEN | 301–306; OPEN at offsets 0, 1 and 3 → 301, 302, 304 |

`.xdstorage.lock` is not part of the folder (the engine recreates it at open). The folder holds
no private data: the titles are `t0` … `t145`.

## What the fixed engine answers on it — the filed numbers of 07

- `list` (the id index): 147 tasks — DONE 142, OPEN 5;
- `inspect`: **CORRUPT** — `Task.by_status [OPEN]: the index answers 3 of 5 records — not returned
  by the search: 209, 220`, and `Task.by_status [DONE]: the index answers 0 of 142 records`
  (the old-folder caveat: the fixed engine navigates the misordered layout alphabetically and
  misroutes — worse for DONE than the pre-fix engine, which answered 142);
- every write to 209 or 220, or to a DONE task, is refused by the engine with
  `object of Task-by_status with id N does not exists` — the records are zombies: visible, not
  changeable.

The tests unpack it into a temporary folder and open it there — never where it lies. To check a
folder of this kind, read `inspect`, not `list --status`: the application answers a status filter
from the records when the index disagrees with them.

## Regenerate

Run the application's classes over an engine build without the fix (swap the `io/github/xdstorage`
packages of the shaded jar for those of such a build) and replay the four batches above into a
fresh folder, one process each; copy the folder here without `.xdstorage.lock`.

UPGRADE (2026-12/08, docs/tasks/2.3.0/08 TME10–12 — that day came): the engine now detects
this layout at the first use of the enum index and REBUILDS the tree from the records in
place at the first find (the ids and the timestamps intact; durable across the reopen). The
pins here flipped to the healed answers (CliZombieTest/CliProcessTest/TmeGoldenRebuildPinTest):
EQUALS(OPEN) = 5 of 5, EQUALS(DONE) = 142 of 142. THE FOLDER STAYS as the eternal red-before
stand: the pins' red-before runs need it exactly as it lies — never regenerate, never open it
in place (the tests work on copies). MANDATORY for every folder of this kind: the first search
through each enum index heals it; a re-population also works (the recipe).
