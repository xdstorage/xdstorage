---
title: "[2.2.0][AUDCLAIMS] Verify the three unverified audit claims: the XML end marker; the short-class-name folder collisions; the metadata caches that never evict"
labels: [2.2.0-train, P2, engine, testing]
status: done (2026-12-02, lane-B: the triage executed — the claim 1 DISPROVEN in the damage class (the loud parse refusal covers the truncation), the claim 2 CONFIRMED (the collision pinned) + the spin task, the claim 3 CONFIRMED mechanically (the documented posture limitation)
---

## Summary

The self-authored evaluation (§3.3.14) carries three claims its own author did NOT verify
(they came from a timed-out sub-audit). The house rule — verify before filing — applies
to them literally: this task is the verification round, and its deliverable is the
triage report with confirmed/dismissed verdicts plus the spun tasks for whatever
confirms.

## The claims

1. **XML has neither an end-of-stream marker nor a journal**: after a hard kill, what
   does an XML-format folder open do — a loud refusal, a silent partial read, a
   recovery? The YAML line has the commit journal + the torn-tail machinery; the XML
   line allegedly has nothing. Verify the reader's behavior on a truncated file, then
   align the posture with tasks 02/06.
2. **Data directories are named by the SHORT class name**: two registered classes with
   the same simple name from different packages collide in one folder (silent mixing?).
   Write the repro (two `com.a.Item` / `com.b.Item`); if it confirms, the design is a
   layout question — the task-07 indexes/ subdirectory precedent (the one-time
   migration pattern) is the template.
3. **The class-metadata caches never evict**: registered entity metadata lives for the
   JVM's lifetime. Verify; the impact assessment is about the hot-redeploy contexts
   (app servers) — for the embedded posture it may be a documented non-issue.

## Scope

1. The three verifications, each with the evidence (the repro or the grep-proof).
2. The triage report in this task: confirmed → the spun task (the number recorded);
   dismissed → the evidence paragraph.
3. No fixes in THIS task (the spins own them) — except a trivial dismissal note in the
   docs if a claim dissolves into "documented behavior".

## Out of scope

The fixes themselves; the XML format redesign (if claim 1 confirms badly, the spin
decides repair-vs-loud with task 06's machinery as the reference).

## Acceptance criteria

- [ ] Three verdicts recorded, each with the evidence.
- [ ] The spins filed (or the dismissals documented).
- [ ] The repro corpus committed if the repros are kept as pins.

Estimate: ~1 session.

## References

- The self-authored evaluation 2026-11-23, §3.3.14 (explicitly marked "не перепроверено")
- Task 07 indexes-subdirectory (the migration-pattern template)
- Tasks 02/06 (the recovery posture the XML verdict aligns to)


## PROGRESS: THE TRIAGE (2026-12-02, lane-B, the probes XdStorageAuditClaimsProbeTest)

### Claim 1 — the XML truncation: DISPROVEN in the damage class

The direct reader-level probe: the truncated XML (cut mid-element) fails the READ
LOUDLY — the parse failure propagates (`catch (Throwable) -> throw parseFailure` in
`XdStorageDefaultObjectsReader`). THE MECHANISM CONFIRMED: the XML line has no sentinel
and no journal — but the damage class alleged ("the silent partial read") does NOT
exist: any truncation/corruption = the parse exception = the open refuses loudly.
THE POSTURE: the process-crash safety rides the atomic rename (the old file intact),
so the crash cannot truncate the file; only the external corruption can, and that is
loud. THE ALIGNED POSTURE with tasks 02/06: no change needed. The honest nuance
recorded: the XML line lacks the JOURNAL-grade power-loss protection (the YAML line
has it via journalWrites) — the pre-existing documented posture (the XML refuses
journalWrites loudly, W-1).

### Claim 2 — the short-class-name folder collision: CONFIRMED (pinned)

The probe: `com.a.Item` + `com.b.Item` -> the naming service resolves BOTH into
`/storage/data/Item/Item-x1.yaml` (the SAME fragment file, the SAME folder). THE
COLLISION IS REAL: two distinct classes sharing the data folder mix/clobber the
fragments. THE SPIN: the layout task (the task-07 indexes/-subdirectory migration
pattern is the template — the FQCN-hash or the FQCN-path folder scheme + the one-time
migration). NOT fixed in lane-B (the layout change = its own task with the compat
chain).

### Claim 3 — the metadata caches never evict: CONFIRMED mechanically

The grep + the reflection probe: `XdStorageClassMetadataRegistry`'s maps
(`classesInfo`, `latestByName`) have no remove/evict/invalidate path anywhere — the
entries live for the JVM's lifetime. THE IMPACT (posture-dependent): the embedded app
(a finite class count, no class unloading) = the DOCUMENTED NON-ISSUE; the app-server
hot-redeploy (the new classloader re-registering the same names — the old Class
objects pinned by the map keys) = the classloader leak. THE SPIN: the documented
limitation in EMBEDDING (the redeploy = the new JVM, the standard embedded posture)
— or the weak-ref keying if the app-server posture ever becomes supported.

### The probes

`XdStorageAuditClaimsProbeTest` ×3 (the claim-1 = the direct reader probe: the
truncated XML throws on the read, the well-formed reads fine; the claim-2 = the
collision pinned; the claim-3 = the reflection probe: no eviction API on the
registry). All green.
