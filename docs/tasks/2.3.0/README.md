# 2.3.0 — the task index

| # | File | Task | Labels | Est. |
|---|---|---|---|---|
| 01 | [enum-range-api](01-enum-range-api.md) | ENUMRANGE (filed by 2.2.0's 73): the enum range API with an EXPLICIT order contract (the name-alphabetical = the tree's order vs the declaration ordinal = the enum's compareTo) — the 2.2.0 round normalized the IN elements and refused the ranges loudly in both forms; the numeric bounds keep refusing | engine, search, feature | 1–2 sess |
| 02 | [child-range-in](02-child-range-in.md) | CHILDRANGE (filed by 2.2.0's 76): the range/IN operators through the child join — the child criterion has ONE operator today (EQUALS, the ladder; the deprecated CONTAINS alias); the expansion design (the per-record filter over the copies — no child-side tree; explain labels the scan honestly) | engine, search, feature | 1–2 sess |
| 03 | [btreeid-string-identity](03-btreeid-string-identity.md) | BTREEID (filed by 2.2.0's 74): the BTreeId Class-object identity vs the persisted-id round-trip — a dual-classloader entity's search-tree lookup misses after the reopen (the tree FILES persist; the lookup answers null); the BUG-B family (the structure records = the FQCN string identity precedent); the @Disabled repro pin = reopenServesTheRebuiltIndex + the Class-keyed identity audit | engine, search, bug | 1–2 sess |

Gates: the design rounds before the implementation (the house rule).
