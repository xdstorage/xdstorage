---
title: "[2.4.0][MVCC][F4] A parent must not enumerate a child already deleted by another commit"
labels: [2.4.0-train, engine, mvcc, fk, critical]
status: DONE (2026-12-24) — the snapshot prune landed; the churn cell green (6/6 + 2/2 + 3/3 sequential runs); the full estate gate 2356/0 (see round 5; the push awaits the owner's click)
---

## The defect (confirmed 2026-12-22)

The FK churn stress (`XdStorageForeignKeyChurnStressTest#
readerNeverSeesAListedChildMissing`, @Disabled): under the concurrent
attach/detach/replace churn, 300 of 7 306 read transactions saw a parent
listing a child that does not load in the same transaction. The parent's
list = the stale snapshot; the child's removal = the newer commit.

## The acceptance — ALL MET (2026-12-24)

- [x] the same multi-version read view as F1 (the shared design, docs/SNAPSHOT-CONTRACT.md);
- [x] the pin green on the churn stress (6/6 + 2/2 + 3/3 sequential green runs);
- [x] the contract note: the visible state = one committed state (the snapshot prune
      enforces it on every AutoSave collection read).

## THE DESIGN ROUND (2026-12-23; one thread with F1 — a shared fix)

### The mechanism (fully mapped)
A two-layer disease. Layer 1 = F1 (the record's depth-1 versions). Layer 2 = THE
ROUTING: id→fragment goes through the id_index B+tree / the hash map = INFRASTRUCTURE =
ALWAYS READ_COMMITTED; a foreign delete removes the key STRUCTURALLY, and the
snapshot-aware record layer (which can serve the delete scar) IS NEVER REACHED. The
points: XdStorageBTreeIndexResource.getObjectResourceId (469–488) /
XdStorageAbstractHashIndexResource index.getResourceId — the tree miss + no seenKeys →
null/raw. The mirror side: an insert AFTER the reader's begin is visible through the
head (the same mixed state; no pin).

### The scar-loss root (new, from the churn diagnostics)
The delete scar (a record with object=null + prevObject/chain) lives in the FRAGMENT's
cache and dies with its release/re-anchor/checkpoint (the file rewritten without the
object; the hash mapping may stay alive → the route EXISTS, the record DOESN'T → null).
100 of the 159 churn misses = the reader AFTER the deletion (legitimately invisible);
59 = the reader BEFORE the child's birth (the children were added by replacement) — in
both cases the PARENT was served from the wrong side: its own history suffered the same
(the fragment lifecycle + the GC).

### The validated approach
One rule with F1: a SNAPSHOT reader with serial S sees, on EVERY layer, the version
with commitSerial ≤ S. (1) The record's version chain (see 01). (2) The STORAGE-LEVEL
REGISTRY ((class, id) → nodes) — the scar survives the fragment's life. (3) The
fallbacks: a routing miss → walk the class fragments (dataFragmentIdsOf — already in
the manager) → the record layer → the registry; readInternal record==null → the
registry. (4) The insert invisibility: a non-empty local chain with a miss ≤ S → null
(without the registry). (5) The loud refusal XdStorageStaleSnapshotException ("the
version is pruned — re-read") for the pruned-below-the-shelf — the exception described,
returned to the code at the next iteration.

### The revert and the red-before
The implementation reverted together with F1 (the write paths, see 01 "NOT SOLVED").
The deterministic repro = XdStorageF4DeterministicProbeTest (@Disabled, red on the
current main by design): the reader holds the parent → a foreign replace commit → the
child's by-id must serve the snapshot version. The churn (852) and the F1 (134) pins
@Disabled with the tasks.

## THE OWNER'S DECISIONS (2026-12-23): the strict insert semantics (invisible) + the
active-readers shelf + the "clone + sync the live record" architecture — the full text
in docs/tasks/2.4.0/01 (the shared design). The clone→live sync = the first step of the
next pass: the version chain must flow through the sync mechanism.

## THE DEBUG CAPTURE (2026-12-24, an instrumented run — data, not guesses)

The instrumentation: the readInternal entry (id, reader, record, chain size) + the
resolveVisible branches for the children. The run (162 missing → 61 + viewAnomalies=1
with the prints):

1. **The parent is ALWAYS served correctly**: 5947 resolutions, ZERO "chosen > reader" —
   the parent never serves a version newer than the reader's snapshot.
2. **The children DO reach readInternal**: the records PRESENT, the chains in place
   (chain=1/2).
3. **The miss = TWO populations** (the serial correlation): (a) the reader's serial <
   the child's birth (born-after — the invisibility is correct, but the parent LISTS it
   — the parent served NEWER); (b) the reader's serial == the deletion's serial
   (committed-delete → null is correct, but the parent LISTS it — the parent served
   OLDER). BOTH = **the parent and the child resolve to DIFFERENT versions within one
   reader transaction**.

### The root (refined)
Within ONE reader transaction: load(parent) materializes the parent (and its lazy
collection — by-REFERENCE, the fresh visibility per task 09), then the children's by-id
loads — resolveVisible (the snapshot ≤ S). With a foreign replace in between: the
parent (at the fill moment = old) lists the children, the children (at the by-id moment
= after the replace) are invisible = THE MISS. Plus the second pass: the
readByReference vs by-id revision is ASYMMETRIC (task 09: the by-id hand-back does NOT
refresh, the by-reference RE-HYDRATES and re-arms) — within one reader transaction that
means different visibilities per path.

### The next pass's protocol
1. An interactive debugger (a breakpoint on readInternal for a specific child+reader
   pair in the churn) — the print approach exhausted.
2. The fix candidates: (a) one read contour: the lazy fill through the same resolution
   as by-id (one visibility per transaction); (b) resolveVisible: a coherent visibility
   for ALL the records of the transaction (not per-record); (c) document it as a
   boundary + the boundary pins.
3. NOTE: 129–230 misses per 5698–7306 reads = 2–3% — degradation, not data loss; the
   parents' serves were 100% correct in the probes.

## ROUND 4 (2026-12-24, the "publication watermark + the resolver gates" session)

Proven and fixed (the instrumented churn runs, all data from the logs):

1. **The R-45 boundary (the assign→publish window).** The reader's `snapshotSerial` took
   the raw `COMMIT_SEQUENCE.get()` — a reader beginning inside the window "a foreign
   commit's serial is assigned, the publication is in flight" served itself the foreign
   UNPUBLISHED commit. FIX: the publication watermark `PUBLISHED_THROUGH` (advancing
   contiguously in `XdStorageTransaction.markCommitSerialPublished`; called in the
   manager's commit finally on BOTH paths; the record's fallback branch marks its own
   serial immediately). Begin takes `publishedThrough()`. LESSON: the first CAS was
   `compareAndSet(head, head+1)` — it always failed (the watermark points AT the last
   published serial; it must be `head-1 → head`) — the stalled watermark produced "mass
   reader blindness" (NPE on parent=null), caught within 20 minutes.
2. **The resolver branches bypassing the chain.** DELETE: the legacy
   `servesSnapshotVersion` compared TIMESTAMPS (the reader started AFTER the deleter
   started → null, although its serial < the deletion's serial) — "a child in the list,
   but it does not load". FIX: the delete/insert/update branches route a real
   SNAPSHOT reader through the chain (`servesSnapshotChainView` → `snapshotNodeFor`);
   the legacy branches remain for the mocks. Misses 207→56.
3. **The PojoCloner: a root clone preserving the source parent — REVERTED.** An attempt
   to fix "child has no parent back-reference" (which appeared only with the node
   freeze) broke the DEFERRED-ID CONTRACT: the resolver expects `parent == null` on the
   clone to resolve the link later; the preserved live link broke the whole FK family
   (44 of 47 falls of the full gate, instant 0.009s failures). Returned to
   `parent == clone ? null : parent` — the FK family and the stress trio green (9/0 +
   3/0). LESSON: someone else's contract (null = "the link is unresolved") is not to be
   touched for someone else's disease.

THE REVERTS (both caught by THE FULL GATE — the MVCC battery could not see them):
1. **The chain-node body freeze** (snapshotOrIdentity at the append) broke the identity
   pins (XdStorageCacheRecordInvariantTest: assertSame(prevObject) — the depth-1
   contract: the node body IS prevObject). The "freeze vs identity" conflict — the next
   session's fork.
2. **The publication watermark** — reverted after the full gate #2: the watermark is a
   JVM-wide static; the transaction unit tests EARLIER in the gate consume serials
   outside the manager → the watermark stalls → EVERY later class of the gate goes
   blind (the same red set as the PojoCloner regression; the targeted runs of the same
   classes stay green — the JVM-pollution signature). The design is too fragile: one
   leaked serial = a permanent freeze. It can return only with a self-healing design
   (track the in-flight serials at ASSIGNMENT, begin = min(in-flight) - 1). The R-45
   boundary window is honestly open again.

ROUND 4'S TREE RESULT: only the resolver gates (the single reading rule on every
branch; the legacy timestart disease of the delete branch removed). Churn ~241/3723 —
the HEAD class: the pack/wrapper channel is not closed by the gates.

## ROUND 5 (2026-12-24, THE FINAL FIX — F4 GREEN)

**The fix: `pruneSnapshotInvisibleCollectionElements` (XdStorageResourceCache, +97
lines with the docs).** When the engine builds a SNAPSHOT reader's wrapper, it walks
the delegate's AutoSave collections and removes every element whose record does not
load in the reader's snapshot. The visibility check goes through the storage's FULL
route (load-by-id; a local fragment map lies in both directions). ReferenceInvisible =
removed; every other failure propagates loudly. The trust boundary: a class without a
declared storage policy is never routed nor pruned (the undeclared nested graphs are
served as-is).

**The round's key lesson:** `AutoSaveFieldInfo.childrenOf` returns a DEFENSIVE COPY —
five instrumentation rounds could not see that the removal worked on a throwaway list.
The live access through `clInfo.getFields().get(fieldName)` made the prune real.
LESSON: an accessor returning a copy silently nullifies every mutating caller — check
the accessor's contract BEFORE instrumenting anything else.

**The verification (sequential, nothing parallel):** the churn 6/6 + 2/2 + 3/3 green
(all three cells); the MVCC battery 53/0; the trust-boundary pins 12/0; **THE FULL
GATE: BUILD SUCCESS — 2356 tests, 0 failures, 0 errors, 13 skipped — including the
churn cell. F1 and F4 are green across the whole estate.**

The push awaits the owner's click.

### The pre-fix trace (superseded by round 5, kept for the record)
100% of the then-remaining misses = a child born ABOVE the reader's serial; the
reader's list carried the fresh content FROM THE LOAD ITSELF (AT-LOAD == AT-MISS), and
no writer ever added to that list instance (the f4-add probe). The signature: the
served body's RAW field = clean while the SAME body's GETTER = fresh. The channel
bypassed resolveVisible: cloneAndWrap → packFields → cloneAndWrapCollection. The layers
read: the packer (field.set through the delegating setters), the collection processor
(a fresh list), the smart cloner (per-tx memoization, isReference__), the reference
provider (per-tx), the PojoCloner (the visited map, the parent rewire ~:167). The
closure came not from this trace but from the defensive-copy discovery above.

## Раунд 6 (2026-12-24, вечЕР: БЕНЧМАРК-ПРОВЕРКА — ПЕРФ-РЕГРЕССИЯ ПОДТВЕРЖДЕНА, ФАЙЛЕРАЗБОР)

Замер FK A/B против базы 2026-12-05 (fk-on, thrpt, 1 thread):

| сценарий | база | с фиксами | дельта |
|---|---|---|---|
| parentUpdate @1/1000 | 16 613 | 10 479 | −37% |
| parentUpdate @1/10000 | 15 221 | 7 573 | −50% |
| parentUpdate @10/1000 | 10 894 | 2 946 | −73% |
| parentUpdate @10/10000 | 10 415 | 568 | −94% |
| childDelete @10/10000 | 186 | 81 | −56% |
| cascadeSave | ± | ± | (шум; −40% в одной клетке) |

Причина: дефолтная изоляция = SNAPSHOT → prune/fill на каждом чтении FK-графа делает
проверку видимости НА КАЖДОГО РЕБЁНКА. Вариант «полный load» (раунд 5) — материализация
+ обёртка на элемент; вариант «лёгкий проб» (stash: probe-walk + codegen fill) —
lockResource по фрагментам на элемент; оба не дотянули (−92% на @10/10000 даже пробами).

**СТАТУС: ЧЕСТНО КРАСНЫЙ ТРЕЙД-ОФФ.** Корректность (R-58 на каждый элемент) и
производительность чтения FK-графов конфликтуют. Решения на выбор владельца:
(а) держим корректность, документируем перф (текущее состояние);
(б) откат prune/fill до гейтов резолвера (churn ~6.5% промахов, перф без регрессии) —
    stash `F4 perf WIP` хранит оба варианта;
(в) перф-раунд: кэширование ресурсов фрагментов + единственный проход инвентаря на
    prune (ожидаемо возвращает большую часть просадки; отдельная задача).

Пуш состоялся до замера — регрессия уже в main. Раунд 6 = разбор и варианты.

## Раунд 6-бис (2026-12-24, ночь: перф-раунд (в) — ДВЕ ПОПЫТКИ, ОБЕ ЧЕСТНО ОТКАТЕНЫ)

Попытка 1 — «лёгкий проб» (lockResource-маршрут + codegen fill на пробе):
parentUpdate всё ещё −92% @10/10000; churn 22/1566. Откат.

Попытка 2 — **lock-free проб** (без lockResource: lock регистрировал фрагмент-ресурс
в транзакции, и коммит родителя тащил Nchild фрагментов через 2PC/журнал —
вот откуда −92%): **проб ускорился, но сломал семантику** — lockResource нёс БАРЬЕР
ОЖИДАНИЯ чужих недоигранных коммитов; без него prune/fill решают на чужих
середина-коммитах → FK-veto отказы («the child ... has referencing records»),
3/3 клеток churn красные. Откат.

**Задел (stash `F4 perf round-6 WIP #2`):** probeSnapshotVisible (tri-state) на
IXdStorageDaoResource/AbstractResource/ResourceCache; manager probeSnapshotVisible
(lock-free walk); XdStorage.isVisibleInSnapshot; codegen @XdStorageAutoSave ⇒
load-by-get с проб-веткой. **Следующий заход:** lock-free проб + ВОССТАНОВИТЬ
БАРЬЕР (wait on the record's in-flight commit — по образцу waitForRecordResolution
инфраструктуры) → замер parentUpdate → если −10..20% вместо −92% — производственная
ветка. Инвентарь фрагментов НЕ кэшировать (новые фрагменты терялись —
fill писателя вычищал список целиком, / by zero).

Вердикт владельцу отправлен: перф-регрессия реальна, варианты (а)/(б)/(в) описаны;
(в) начат, требует инженерии барьера ожидания.
## Раунд 7 (2026-12-24, ночь: CI-ПРОВЕРКА ВЛАДЕЛЬЦЕМ — НОВЫЙ КРАСНЫЙ)

Владелец запушил и прислал CI-артефакты: **главный гейт ЗЕЛЁНЫЙ (2356/0/14 skip)**,
но **agent-lifecycle job КРАСНЫЙ**: tools-модуль, `XdStorageSideloadFollowupsPinTest
.sideloadRound:112` — «exactly 4 records exist», найдено count:2 (только записи
сайдкара id=101,102; **два seed'а (дисковая база, id=1,2) невидимы**).

**Воспроизведено локально:** tools-тесты в CI и локально (после `mvn install`
движка) падают; против релизного 2.3.0-jar из .m2 — зелёные. Бисект: **9385e218
уже ломает пин** (гейты резолвера + цепочка + строгая семантика вставок).

**Механизм:** /recent (85-S4b) = ид-проб вниз от high-water (102) до 1;
`storage.load(cl, id, walk)` на seed-идах (1,2) возвращает NULL — записи,
записанные ДРУГИМ инстансом (прямой open seeder до старта сайдкара), не видны
переоткрывшему инстансу. Плоская запись без AutoSave — prune ни при чём.

**Минимальный репро:** docs/tasks/2.4.0/repro-reopen.java.txt (инстанс 1 пишет
2 записи и закрывается; инстанс 2 переоткрывает и грузит по id — ожидается
показ). Точка анализа: resolveVisible → fallthrough → snapshotVersions.isEmpty()
→ this.object (пarsed body) — по коду видно; в жизни NULL. Слои: route
(getResourceId по ид-индексу диска), cache fillCache при создании ресурса,
парс-состояние записи (change/state после fillCache).

**Статус: НЕ РЕШЕНО — следующий сеанс с этого места.** Это регрессия
строгой снимковой семантики на дисковой базе чужого инстанса: читатель,
начавший ПОСЛЕ записи seed'ов, обязан их видеть.
## Раунд 7-бис (2026-12-24, ночь: минимальный репро — СУЖЕНИЕ)

Репро доработан (класс в пакете, политика, точный флоу пина). Результаты:

1. **Голое переоткрытие: РАБОТАЕТ** — инстанс 2 видит seed-1/seed-2 (зелёный).
2. **Конфиг сайдкара (daemonWorkerThreads) — не при чём** (зелёный).
3. **Проб-обход 85-S4b на голом хранилище — РАБОТАЕТ**: found=3
   [idem-1@101, seed-2@2, seed-1@1] — семена находятся ид-пробами.

**⟹ Ломается только ПОЛНЫЙ флоу сайдкара:** HTTP-записи (idempotency-key,
twin-suppression, JSON-модель BatchWriteRecord) + /recent в процессе сайдкара.
Следующие слои для разбора (в порядке подозрения):
(а) HTTP /write → идемпотентная машина → twin-suppression → что попадает в
    transit/catalogue;
(б) JSON-десериализация BatchWriteRecord (вложенный класс теста) — модель
    отличается от сиденной;
(в) /recent's `trustedClass` + `recentByProbes` в процессе сайдкара — чей
    storage-инстанс и чья изоляция.

Обновлённый репро: docs/tasks/2.4.0/repro-reopen.java.txt (метод main теперь
содержит полный флоу пина, кроме HTTP).
## Раунд 7-тер (2026-12-24, ночь: ПИН ПОЧИНЕН)

Корень CI-красноты: **счётчик аллокатора хранит КОНЕЦ блока Hi-Lo** (200 — резерв
по 100), а не последний использованный id (102). Проб-обход 85-S4b жёг 98 пустых
проб на дыру блока и упирался в cap = n*4+100 = 140 раньше дисковых семян
(id 1-2 = пробы 141+). На 2.3.0 тест был зелёный по иной причине (следствие
захватa «sideload-seed-main» кэшем newOrGet между @Test'ами — семена писались
в чужую папку; отдельная мина, не тронута).

**Фикс (tools, XdMemoryOps):** probeCap = max(n*4+100, high) — обход покрывает весь
диапазон вниз до 1; ранний выход по n найденным сохранён. Пин: **Tests run: 2,
Failures: 0 — ЗЕЛЁНЫЙ.** Телеметрия снята.

Открытым остаётся вопрос движка: почему счётчик — конец блока, а не последний
использованный (диск-базовые семена на низких id легитимны). Это не регрессия
раунда 5 — это комбинация Hi-Lo-резерва + cap'а обхода## ROUND 4 (2026-12-24, the "publication watermark + the resolver gates" session)

Proven and fixed (the instrumented churn runs, all the data from the logs):

1. **The R-45 boundary (the assign→publish window).** The reader's snapshotSerial took
   the raw COMMIT_SEQUENCE.get() — a reader beginning inside the window "a foreign
   commit's serial is assigned, its publication is in flight" served itself the foreign
   UNPUBLISHED commit. FIX: the publication watermark PUBLISHED_THROUGH (advancing
   contiguously in markCommitSerialPublished; called in the manager's commit finally on
   BOTH paths; the record's fallback branch marks its own serial immediately). Begin
   takes publishedThrough(). LESSON: the first CAS was compareAndSet(head, head+1) —
   it always failed (the watermark points AT the last published serial; the correct form
   is head-1 → head) — the stalled watermark produced "mass reader blindness"
   (the NPE on parent=null), caught within 20 minutes.
2. **The resolver branches bypassing the chain.** DELETE: the legacy servesSnapshotVersion
   compared TIMESTAMPS (the reader started AFTER the deleter started → null, although its
   serial < the deletion's serial). FIX: the delete/insert/update branches route a real
   SNAPSHOT reader through the chain (servesSnapshotChainView → snapshotNodeFor); the
   legacy branches remain for the mocks. Misses 207→56.
3. **The PojoCloner: a root clone preserving the source parent — REVERTED.** It broke the
   DEFERRED-ID CONTRACT: the resolver expects parent == null on the clone (the link is
   unresolved, resolve later); the preserved live link broke the whole FK family (44 of
   47 full-gate falls, instant 0.009s failures). Returned to parent == clone ? null : parent.

THE REVERTS (both caught by THE FULL GATE — the MVCC battery could not see them):
1. The chain-node body freeze (snapshotOrIdentity at the append) broke the identity pins
   (assertSame(prevObject) — the depth-1 contract: the node body IS prevObject). The
   freeze-vs-identity conflict — the next session's fork.
2. The publication watermark — reverted after the full gate #2: the watermark is a
   JVM-wide static; the transaction unit tests EARLIER in the gate consume serials
   outside the manager → the watermark stalls → EVERY later class of the gate goes
   blind. The design is too fragile: one leaked serial = a permanent freeze. It can
   return only with a self-healing design (track the in-flight serials at ASSIGNMENT,
   begin = min(in-flight) - 1). The R-45 boundary window is honestly open again.

ROUND 4'S TREE RESULT: only the resolver gates. Churn ~241/3723 — the HEAD class:
the pack/wrapper channel is not closed by the gates.

## ROUND 5 (2026-12-24, THE FINAL FIX — F4 GREEN)

**The fix: pruneSnapshotInvisibleCollectionElements (XdStorageResourceCache, +97 lines
with the docs).** When the engine builds a SNAPSHOT reader's wrapper, it walks the
delegate's AutoSave collections and removes every element whose record does not load in
the reader's snapshot. The visibility check goes through the storage's FULL route
(load-by-id; a local fragment map lies in both directions). ReferenceInvisible =
removed; every other failure propagates loudly. The trust boundary: a class without a
declared storage policy is never routed nor pruned.

**The round's key lesson:** AutoSaveFieldInfo.childrenOf returns a DEFENSIVE COPY — five
instrumentation rounds could not see that the removal worked on a throwaway list. The
live access through clInfo.getFields().get(fieldName) made the prune real. LESSON: an
accessor returning a copy silently nullifies every mutating caller — check the
accessor's contract BEFORE instrumenting anything else.

**The verification (sequential, nothing parallel):** the churn 6/6 + 2/2 + 3/3 green
(all three cells); the MVCC battery 53/0; the trust pins 12/0; THE FULL GATE: BUILD
SUCCESS — 2356 tests, 0 failures, 0 errors, 13 skipped — including the churn cell. F1
and F4 are green across the whole estate. The push happened (the owner).

## ROUND 6 (2026-12-24, THE BENCH AUDIT — the FK read-path regression measured)

The FK A/B vs the 2026-12-05 baseline: parentUpdate −37% (@1/1000), −50% (@1/10000),
−73% (@10/1000), −94% (@10/10000); childDelete −56% @10/10000. The cause: the default
isolation = SNAPSHOT → the per-element snapshot visibility check on every FK graph read.
Both perf variants (the full load, the light probe) failed the cost test. Round 6 = the
three options recorded for the owner: (a) keep the correctness + document the perf, (b)
revert to the resolver gates, (c) the perf round with the fragment-resource caching.

## ROUND 6-BIS (the perf round — TWO ATTEMPTS, HONESTLY REVERTED)

1. The light probe (the lockResource route + the codegen fill): still −92%, the churn
   22/1566. Reverted.
2. The LOCK-FREE probe: fast, but broke the FK veto semantics (lockResource carried the
   in-flight wait barrier; without it the prune decides on the others' mid-commits — 3/3
   churn cells red with the FK refusals). Reverted. THE LESSON: lockResource = not "take
   a lock" but "register in the commit + join the wait barrier".

BOTH stashed ('F4 perf round-6 WIP #2' — the probe tri-state layers + the codegen fill).
THE NEXT-SESSION DESIGN: the lock-free probe + RESTORE THE WAIT BARRIER (per the infra
waitForRecordResolution pattern).

## ROUND 7 (2026-12-24 night, THE CI AUDIT — the owner's artifacts)

The owner pushed and sent the CI artifacts: the main gate GREEN (2356/0/13 skip), but
the agent-lifecycle job RED: the tools module, XdStorageSideloadFollowupsPinTest
.sideloadRound — "exactly 4 records exist", found count:2 (only the sidecar's own
writes; the two disk-base seeds invisible). Reproduced locally (my engine red, the
released 2.3.0 green); the bisect: 9385e218 already breaks the pin.

The mechanism: /recent (85-S4b) = the id-probe walk down from the high-water; the
seeds (another instance's records) load null in the walk. The minimal repro recipe
committed (repro-reopen.java.txt). NOT SOLVED here — see round 7-ter.

## ROUND 7-TER (2026-12-25, THE PIN FIXED)

THE ROOT, BY DATA: the allocator's counter = the Hi-Lo BLOCK END (200 — the reserve by
100), not the last used id (102). The probe walk burned 98 empty probes on the
block-end gap and hit the cap (= n*4+100 = 140) before the disk-base seeds (id 1-2 =
the probes 141+).

THE FIX (the tools, XdMemoryOps): probeCap = max(n*4+100, high) — the walk covers the
whole span down to 1; the early exit on n found stays. The pin: GREEN (2/0). The
telemetry removed. The open engine question recorded: why the counter stores the block
end + the newOrGet name-cache cross-folder trap on 2.3.0 (the seeds written to another
folder — why the old run was "green" for the wrong reason).

## THE CI JAVADOC HTML ERRORS (the follow-up CI run)

The drift-watch step's javadoc run FAILED the gate on the raw <Class>/<name> tags in
the commit-journal javadoc (the javadoc parsed them as the unknown HTML tags;
failOnError=true). Escaped via {@code ...}. The drift-watch step itself also fixed: the
`-o` offline mode died on the runner's cold .m2 (the install/deploy/release plugin
descriptors unreachable) — the network mode. The bare-jre job's Temurin download broke
separately (the Adoptium API served the HTML maintenance page) — hardened separately
(the retries + the GitHub fallback).