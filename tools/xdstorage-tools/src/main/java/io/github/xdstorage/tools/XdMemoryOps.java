package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * MEMORY-MCP: the knowledge-read ops over ONE open storage — the shared engine for
 * the agent surfaces (the MCP {@code memory_*} tools in {@link XdMcp}, the sidecar's
 * HTTP endpoints in {@link XdSidecar}). READ-ONLY by construction: every op reads
 * through the given storage — a read-only mount serves it exactly like the
 * seat-holder (MULTIREAD), and the trust gate is inherited from
 * {@link XdAgentAccess#trustedClass}.
 *
 * <p>The reason this class exists: the agent harnesses used to answer every memory
 * question with a FULL-CLASS export pulled over HTTP (the per-call scan on the
 * caller's side) — or worse, the agents grepped the data YAML files directly,
 * bypassing the engine. These ops move the scan INTO the engine process, keep the
 * answers small (the shallow records, the limits), and embed the recommendation
 * hints: a zero-hit search points at {@code memory_labels}, a read miss points at
 * {@code memory_search} — the agent gets the next step inside the answer it already
 * has, and never needs the raw files.</p>
 */
public final class XdMemoryOps {

    private XdMemoryOps() {
    }

    /** The orientation map: the labels with the record counts, the biggest first,
     *  optionally filtered by the minimum count. */
    /** THE READ-YOUR-WRITES HINT (the collab api-read-your-writes): the overview
     *  surfaces serve the FOLDED view — the freshest writes may be missing until
     *  the next fold. The hint rides the empty answers and names the deep
     *  surfaces that see everything immediately. */
    static final String FOLDED_LAG_HINT = "the folded view may lag the freshest writes —"
            + " the deep surfaces (memory_read, storage_fulltext_search) see everything"
            + " immediately; the overview refreshes at the next fold";

    public static Map<String, Object> tagCounts(final IXdFileStorage storage, final String folder,
                                                final String className, final int minCount) throws Exception {
        // 78 AGENTUX: the EMPTY base is not the trust-gate refusal — the fresh
        // base declares no classes (nothing saved yet); the honest answer names
        // the next step instead of the misleading guard error
        final Map<String, Object> raw = labelMapOrEmptyAnswer(storage, folder, className, minCount);
        if (raw.containsKey("hint") && !raw.containsKey("total")) {
            raw.put("hint", raw.get("hint") + " " + FOLDED_LAG_HINT);
            return raw;   // the honest empty-base answer (78) + the lag note
        }
        @SuppressWarnings("unchecked")
        final Map<String, Number> tags = (Map<String, Number>) raw.get("labels");
        final Map<String, Number> filtered = new TreeMap<>();
        if (tags != null) {
            for (final Map.Entry<String, Number> entry : tags.entrySet()) {
                if (entry.getValue() == null || entry.getValue().longValue() >= minCount) {
                    filtered.put(entry.getKey(), entry.getValue());
                }
            }
        }
        final Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("class", className);
        answer.put("min_count", minCount);
        answer.put("distinct_tags", filtered.size());
        answer.put("labels", filtered);
        if (filtered.isEmpty()) {
            // the READ-YOUR-WRITES: zero labels = the empty base OR the fold lag —
            // the answer names the difference instead of a bare zero
            answer.put("hint", "no labels under min_count " + minCount + " — " + FOLDED_LAG_HINT);
        }
        return answer;
    }

    /** 78 AGENTUX: the empty base is not the trust-gate refusal — the fresh base
     *  declares no classes (nothing saved yet). The honest empty answer names the
     *  next step; a DECLARED-but-foreign class keeps the loud guard. */
    private static Map<String, Object> labelMapOrEmptyAnswer(final IXdFileStorage storage,
            final String folder, final String className, final int minCount) throws Exception {
        try {
            return XdAgentAccess.labelMap(storage, folder, className);
        } catch (final Exception undeclared) {
            // THE FRESH BASE = no MODEL.yaml at all (describe refuses it loudly) —
            // the honest empty answer instead of the misleading trust-gate error;
            // a DECLARED-but-foreign class (the model exists without the class or
            // without the data) keeps the loud guard
            if (!java.nio.file.Files.exists(java.nio.file.Paths.get(folder, "MODEL.yaml"))) {
                final Map<String, Object> answer = new LinkedHashMap<>();
                answer.put("class", className);
                answer.put("min_count", minCount);
                answer.put("distinct_tags", Integer.valueOf(0));
                answer.put("labels", new TreeMap<>());
                answer.put("hint", "the base is EMPTY — no classes declared yet;"
                        + " memory_write creates the first document");
                return answer;
            }
            final Map<String, Object> model = io.github.xdstorage.agent.XdAgentStore
                    .describe(java.nio.file.Paths.get(folder));
            // 78: the fresh base's model renders classes as an EMPTY STRING (the
            // empty YAML section), a declared model = the List — both = the empty
            final Object classes = model == null ? null : model.get("classes");
            if (classes == null
                    || (classes instanceof String && ((String) classes).isBlank())
                    || (classes instanceof List && ((List<?>) classes).isEmpty())) {
                final Map<String, Object> answer = new LinkedHashMap<>();
                answer.put("class", className);
                answer.put("min_count", minCount);
                answer.put("distinct_tags", Integer.valueOf(0));
                answer.put("labels", new TreeMap<>());
                answer.put("hint", "the base is EMPTY — no classes declared yet;"
                        + " memory_write creates the first document");
                return answer;
            }
            throw undeclared;   // the classes exist, the requested one is foreign — the guard stands
        }
    }

    /** The search: by tags (the ANY-of indexed path — {@link XdAgentAccess#queryByLabels}),
     *  by free text over the chosen fields (the honest server-side scan), or both.
     *  The fields whitelist names the record map keys (slug/description/body/type/author/…;
     *  the default = slug, description, body). The limit caps the answer. */
    public static Map<String, Object> search(final IXdFileStorage storage, final String folder,
                                             final String className, final String labelsCsv,
                                             final String text, final String fieldsCsv,
                                             final int limit) throws Exception {
        final List<String> fields = new ArrayList<>();
        if (fieldsCsv != null && !fieldsCsv.isBlank()) {
            for (final String field : fieldsCsv.split(",")) {
                if (!field.isBlank()) {
                    fields.add(field.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        if (fields.isEmpty()) {
            fields.add("slug");
            fields.add("description");
            fields.add("labels");
        }
        final List<Map<String, Object>> candidates;
        if (labelsCsv != null && !labelsCsv.isBlank()) {
            @SuppressWarnings("unchecked")
            final Map<String, Object> tagged = XdAgentAccess.queryByLabels(storage, folder, className, labelsCsv);
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> records = (List<Map<String, Object>>) tagged.get("records");
            candidates = records == null ? new ArrayList<>() : records;
        } else {
            @SuppressWarnings("unchecked")
            final Map<String, Object> dump = XdAgentAccess.exportClass(storage, folder, className);
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> records = (List<Map<String, Object>>) dump.get("records");
            candidates = records == null ? new ArrayList<>() : records;
        }
        // 73 SEARCHFIX (the QWEN addendum #18): the multi-word text used to match
        // as ONE substring (the phrase) — «prompt sidebatch» answered 0 while each
        // word alone found its records. The contract = the WORD-LEVEL AND over the
        // concatenated fields (a word may land in any of the fields; every word
        // must appear). The ranked full-body search = /fts (the stems, the BM25).
        final List<String> needleWords = new ArrayList<>();
        if (text != null && !text.isBlank()) {
            for (final String word : text.toLowerCase(Locale.ROOT).trim().split("\\s+")) {
                if (!word.isBlank()) {
                    needleWords.add(word);
                }
            }
        }
        final List<Map<String, Object>> hits = new ArrayList<>();
        for (final Map<String, Object> record : candidates) {
            if (!needleWords.isEmpty()) {
                final StringBuilder haystack = new StringBuilder();
                for (final String field : fields) {
                    haystack.append(' ').append(record.get(field));
                }
                final String hay = haystack.toString().toLowerCase(Locale.ROOT);
                boolean allWords = true;
                for (final String word : needleWords) {
                    if (!hay.contains(word)) {
                        allWords = false;
                        break;
                    }
                }
                if (!allWords) {
                    continue;
                }
            }
            if (hits.size() < limit) {
                hits.add(record);
            }
        }
        final Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("class", className);
        answer.put("mode", needleWords.size() > 1 ? "and-of-words" : "substring");
        answer.put("count", hits.size());
        answer.put("records", hits);
        if (hits.isEmpty()) {
            answer.put("hint", "0 hits — start the overview with memory_labels (the label counts map),"
                    + " then re-search by one of the tags; the text path matches the words AND"
                    + " over slug/description/labels only — the bodies live in the ranked /fts");
        }
        return answer;
    }

    /** The direct read by id — no slug lookup, no caller-side export scan.
     *  The miss carries the {@code memory_search} recommendation. */
    public static Map<String, Object> readById(final IXdFileStorage storage, final String folder,
                                               final String className, final long id) throws Exception {
        return readById(storage, folder, className, String.valueOf(id));
    }

    /** QWENFIXES #10 (69 COMMONPROJECT): the STRING-id form — the reference classes
     *  (ProjectEntry "common", SkillEntry slugs-as-ids) were unreadable: the numeric
     *  parse refused before the lookup. The match = the string-equality on the
     *  rendered id (the numeric records compare equal through their string form). */
    public static Map<String, Object> readById(final IXdFileStorage storage, final String folder,
                                               final String className, final String id) throws Exception {
        // SIDELOAD: the direct load through the engine's id index — the scan below exported
        // the WHOLE class per read (0.66 s per /read at 78k records, growing with the base).
        final Class<?> cl = XdAgentAccess.trustedClass(folder, className);
        final Class<?> idType = idFieldType(cl);
        if (idType == Long.class || idType == long.class || idType == Integer.class || idType == int.class
                || idType == String.class) {
            final Object key = typedId(idType, id);
            final Object record = key == null ? null : loadOne(storage, cl, key);
            final Map<String, Object> answer = new LinkedHashMap<>();
            if (record != null) {
                answer.put("found", Boolean.TRUE);
                answer.put("record", XdAgentAccess.recordMap(cl, record));
            } else {
                answer.put("found", Boolean.FALSE);
                answer.put("hint", "no " + className + " with id " + id
                        + " — use memory_search (by tags or text) to locate the slug first");
            }
            return answer;
        }
        // an exotic id type: the string-equality scan stays the fallback
        for (final Map<String, Object> record : exportRecords(storage, folder, className)) {
            final Object recordId = record.get("id");
            if (recordId != null && String.valueOf(recordId).equals(id)) {
                final Map<String, Object> answer = new LinkedHashMap<>();
                answer.put("found", Boolean.TRUE);
                answer.put("record", record);
                return answer;
            }
        }
        final Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("found", Boolean.FALSE);
        answer.put("hint", "no " + className + " with id " + id
                + " — use memory_search (by tags or text) to locate the slug first");
        return answer;
    }

    /** The declared type of the class's {@code @XdStorageObjectId} field (superclasses included). */
    private static Class<?> idFieldType(final Class<?> cl) {
        for (Class<?> c = cl; c != null && c != Object.class; c = c.getSuperclass()) {
            for (final java.lang.reflect.Field field : c.getDeclaredFields()) {
                if (field.isAnnotationPresent(io.github.xdstorage.annotations.XdStorageObjectId.class)) {
                    return field.getType();
                }
            }
        }
        return null;
    }

    /** The rendered id converted to the id field's type; null when it cannot be one (= not found). */
    private static Object typedId(final Class<?> idType, final String id) {
        try {
            if (idType == Long.class || idType == long.class) {
                return Long.valueOf(id.trim());
            }
            if (idType == Integer.class || idType == int.class) {
                return Integer.valueOf(id.trim());
            }
            return id;
        } catch (final NumberFormatException notThisType) {
            return null;
        }
    }

    private static Object loadOne(final IXdFileStorage storage, final Class<?> cl, final Object id)
            throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction();
        try {
            return storage.load(cl, id, tx);
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    /** The id window — the overview slice without the full export. */
    public static Map<String, Object> readRange(final IXdFileStorage storage, final String folder,
                                                final String className, final long fromId,
                                                final long toId, final int limit) throws Exception {
        // 85-S4b: the numeric-id classes walk the window through the id index —
        // O(window + the capped probe span), never the full export (the PR's S4
        // finding extended to the window endpoints; the export grew with the base)
        try {
            final Class<?> cl = XdAgentAccess.trustedClass(folder, className);
            final Class<?> idType = idFieldType(cl);
            if (idType == Long.class || idType == long.class || idType == Integer.class
                    || idType == int.class) {
                return rangeByProbes(storage, cl, className, fromId, toId, limit);
            }
        } catch (final Exception exoticOrForeign) {
            // the exotic id type / the trust refusal — the legacy export path answers
        }
        final List<Map<String, Object>> window = new ArrayList<>();
        for (final Map<String, Object> record : exportRecords(storage, folder, className)) {
            final Object recordId = record.get("id");
            if (recordId instanceof Number) {
                final long value = ((Number) recordId).longValue();
                if (value >= fromId && value <= toId && window.size() < limit) {
                    window.add(record);
                }
            }
        }
        final Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("class", className);
        answer.put("from_id", fromId);
        answer.put("to_id", toId);
        answer.put("count", window.size());
        answer.put("records", window);
        return answer;
    }

    /** The newest records first (the id order as the recency proxy — the engine ids
     *  grow monotonically per the Hi-Lo allocation). */
    /** 85-S4b: the id-index window — the probes from_id..to_id, one transaction,
     *  the span capped (the sparse ranges answer the honest partial marker instead
     *  of the unbounded walk). */
    private static Map<String, Object> rangeByProbes(final IXdFileStorage storage, final Class<?> cl,
                                                     final String className, final long fromId,
                                                     final long toId, final int limit)
            throws Exception {
        final List<Map<String, Object>> window = new ArrayList<>();
        int probes = 0;
        final int probeCap = Math.max(limit * 4, 1000);
        boolean partial = false;
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            for (long id = fromId; id <= toId && window.size() < limit; id++) {
                if (++probes > probeCap) {
                    partial = true;
                    break;
                }
                final Object record = storage.load(cl, id, tx);
                if (record != null) {
                    window.add(XdAgentAccess.recordMap(cl, record));
                }
            }
        } finally {
            storage.rollbackTransaction(tx);
        }
        final Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("class", className);
        answer.put("from_id", fromId);
        answer.put("to_id", toId);
        answer.put("count", window.size());
        answer.put("records", window);
        if (partial) {
            answer.put("scannedPartial", Boolean.TRUE);
        }
        return answer;
    }

    public static Map<String, Object> recent(final IXdFileStorage storage, final String folder,
                                             final String className, final int n) throws Exception {
        // 85-S4b: the numeric-id classes probe downward from the allocator's
        // high-water mark — O(n + the capped miss span), never the full export
        try {
            final Class<?> cl = XdAgentAccess.trustedClass(folder, className);
            final Class<?> idType = idFieldType(cl);
            if (idType == Long.class || idType == long.class || idType == Integer.class
                    || idType == int.class) {
                final Map<String, Object> probed = recentByProbes(storage, cl, n);
                if (probed != null) {
                    if (probed.get("count") instanceof Number
                            && ((Number) probed.get("count")).longValue() == 0L) {
                        probed.put("hint", "no records visible — " + FOLDED_LAG_HINT);
                    }
                    return probed;
                }
            }
        } catch (final Exception exoticOrForeign) {
            // 78 AGENTUX: the NOT-DECLARED class on a fresh base = the honest empty
            // answer (the overview surface, not the loud guard); a DECLARED-but-
            // unloadable class keeps the loud guard by rethrowing below
            final String message = String.valueOf(exoticOrForeign.getMessage());
            if (message.contains("not declared in this")) {
                final Map<String, Object> answer = new LinkedHashMap<>();
                answer.put("class", className);
                answer.put("count", 0);
                answer.put("records", new ArrayList<Map<String, Object>>());
                answer.put("hint", "the base carries no " + className + " yet — "
                        + FOLDED_LAG_HINT);
                return answer;
            }
            // the exotic id type / the trust refusal / the absent counter — the legacy path
        }
        final List<Map<String, Object>> sorted = new ArrayList<>(exportRecords(storage, folder, className));
        sorted.sort(Comparator.comparingLong((Map<String, Object> record) -> {
            final Object id = record.get("id");
            return id instanceof Number ? ((Number) id).longValue() : Long.MIN_VALUE;
        }).reversed());
        final List<Map<String, Object>> head = sorted.size() > n ? sorted.subList(0, n) : sorted;
        final Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("class", className);
        answer.put("count", head.size());
        answer.put("records", head);
        if (head.isEmpty()) {
            answer.put("hint", "no records visible — " + FOLDED_LAG_HINT);
        }
        return answer;
    }

    /** 85-S4b: the newest n through the downward id probes from the allocator's
     *  high-water mark (the counter record's id = the entity Class itself). The
     *  counter absent (the never-generated class) = null → the legacy fallback. */
    private static Map<String, Object> recentByProbes(final IXdFileStorage storage, final Class<?> cl,
                                                      final int n) throws Exception {
        Long high = null;
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final io.github.xdstorage.idgeneration.XdStorageLongIdCounterRecord counter = storage.load(
                    io.github.xdstorage.idgeneration.XdStorageLongIdCounterRecord.class, cl, tx);
            if (counter != null && counter.getCounter() != null) {
                high = counter.getCounter();
            }
        } finally {
            storage.rollbackTransaction(tx);
        }
        if (high == null || high <= 0) {
            return null;
        }
        final List<Map<String, Object>> head = new ArrayList<>();
        int probes = 0;
        // F4 (2026-12-24): the allocator's counter = the BLOCK END (the Hi-Lo reservation
        // by 100), not the last used id — the block-end gap (200..103 in the pin) eats the
        // old cap (140) before the walk reaches the disk-base records at the low ids
        // (the sideload pin: count 2 instead of 4 — the seeds at 1..2 never probed).
        // The cap covers the whole downward span to id 1; the walk still stops early
        // once n records are found.
        final int probeCap = Math.max(n * 4 + 100, (int) Math.min(high, 1_000_000L));
        final IXdStorageTransaction walk = storage.beginTransaction(60_000L);
        try {
            for (long id = high; id >= 1 && head.size() < n; id--) {
                if (++probes > probeCap) {
                    break;
                }
                final Object record = storage.load(cl, id, walk);
                if (record != null) {
                    head.add(XdAgentAccess.recordMap(cl, record));
                }
            }
        } finally {
            storage.rollbackTransaction(walk);
        }
        final Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("class", cl.getSimpleName());
        answer.put("count", head.size());
        answer.put("records", head);
        return answer;
    }

    /** The task graph: the tasks by status/train (the indexed seeks — the no-args
     *  default = the OPEN working set). */
    public static Map<String, Object> tasks(final IXdFileStorage storage, final String folder,
                                            final String status, final String train,
                                            final String hydrate) throws Exception {
        final String wantedStatus = status == null || status.isBlank() ? "OPEN" : status.trim();
        List<Map<String, Object>> records = queryRecords(storage, folder, "TaskEntry",
                "by_status", wantedStatus.toUpperCase(Locale.ROOT));
        if (train != null && !train.isBlank()) {
            final List<Map<String, Object>> filtered = new ArrayList<>();
            for (final Map<String, Object> record : records) {
                if (train.equals(String.valueOf(record.get("train")))) {
                    filtered.add(record);
                }
            }
            records = filtered;
        }
        // THE TASK HYDRATION (the collab task task-read-hydration, the mcp-comfort-
        // review finding 1): the opt-in hydrate=body inlines the paragraph bodies
        // (capped, the honest truncation marker) and the acceptances into the list
        // records — the task-centric workflows (the collab protocol lives on the
        // tasks!) stop paying the 3-call id dance. The list WITHOUT the hydrate
        // stays cheap (the shells).
        final boolean hydrated = hydrate != null && !hydrate.isBlank()
                && !"false".equalsIgnoreCase(hydrate.trim());
        if (hydrated && !records.isEmpty()) {
            hydrateTasks(storage, records);
        }
        final Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("count", records.size());
        answer.put("records", records);
        if (hydrated && !records.isEmpty()) {
            answer.put("hydrated", Boolean.TRUE);
        }
        // 80 KBFRICTION F4 (QWEN's «task overview»): the status histogram rides
        // EVERY answer — the board shape in one call (the OPEN count = the working
        // set, the DONE = the progress); the cheap aggregate over one indexed query
        final Map<String, Integer> counts = new TreeMap<>();
        for (final String known : List.of("OPEN", "WIP", "DONE")) {
            counts.put(known, 0);
        }
        for (final Map<String, Object> record : queryRecords(storage, folder,
                "TaskEntry", "by_status", "OPEN")) {
            counts.merge("OPEN", 1, Integer::sum);
        }
        for (final Map<String, Object> record : queryRecords(storage, folder,
                "TaskEntry", "by_status", "DONE")) {
            counts.merge("DONE", 1, Integer::sum);
        }
        answer.put("board", counts);
        return answer;
    }

    /** THE HYDRATION CAP: the inlined body = the first 1200 chars + the honest
     *  truncation marker (the full text = the record query by the paragraph id). */
    static final int HYDRATE_BODY_CAP = 1200;

    /** The hydration walk: for each shallow task record, resolve the paragraph
     *  references into the capped concatenated body and the acceptance references
     *  into the inline {criteria, done} maps. The own read tx; the failures leave
     *  the fields absent (the shells stay honest). */
    private static void hydrateTasks(final IXdFileStorage storage,
                                     final List<Map<String, Object>> records) throws Exception {
        final io.github.xdstorage.transaction.IXdStorageTransaction tx =
                storage.beginTransaction(60_000L);
        try {
            for (final Map<String, Object> record : records) {
                final Object paragraphsRef = record.get("paragraphs");
                if (paragraphsRef instanceof List) {
                    final StringBuilder body = new StringBuilder();
                    int totalChars = 0;
                    for (final Object ref : (List<?>) paragraphsRef) {
                        final Long paragraphId = referenceId(ref);
                        if (paragraphId == null) {
                            continue;
                        }
                        final io.github.xdstorage.model.TaskParagraphEntry paragraph =
                                storage.load(io.github.xdstorage.model.TaskParagraphEntry.class,
                                        paragraphId, tx);
                        if (paragraph == null || paragraph.getBody() == null) {
                            continue;
                        }
                        final String text = paragraph.getBody();
                        totalChars += text.length();
                        if (body.length() > 0) {
                            body.append("\n\n");
                        }
                        body.append(text);
                    }
                    final String full = body.toString();
                    if (!full.isEmpty()) {
                        if (full.length() > HYDRATE_BODY_CAP) {
                            record.put("body", full.substring(0, HYDRATE_BODY_CAP)
                                    + "… [truncated: " + full.length() + " chars total —"
                                    + " the deep read = storage_query TaskParagraphEntry by the"
                                    + " paragraph ids]");
                            record.put("bodyTruncated", Boolean.TRUE);
                        } else {
                            record.put("body", full);
                        }
                        record.put("bodyChars", totalChars);
                    }
                }
                final Object acceptancesRef = record.get("acceptances");
                if (acceptancesRef instanceof List && !((List<?>) acceptancesRef).isEmpty()) {
                    final List<Map<String, Object>> inline = new ArrayList<>();
                    for (final Object ref : (List<?>) acceptancesRef) {
                        final Long acceptanceId = referenceId(ref);
                        if (acceptanceId == null) {
                            continue;
                        }
                        final io.github.xdstorage.model.TaskAcceptanceEntry acceptance =
                                storage.load(io.github.xdstorage.model.TaskAcceptanceEntry.class,
                                        acceptanceId, tx);
                        if (acceptance == null) {
                            continue;
                        }
                        final Map<String, Object> item = new LinkedHashMap<>();
                        item.put("criteria", acceptance.getCriteria());
                        item.put("done", acceptance.isDone());
                        inline.add(item);
                    }
                    if (!inline.isEmpty()) {
                        record.put("acceptancesInline", inline);
                    }
                }
            }
        } finally {
            try {
                storage.rollbackTransaction(tx);
            } catch (final Exception ignored) {
                // the read-only hydration
            }
        }
    }

    /** The «Class#id» reference string → the id; the non-reference values = null. */
    private static Long referenceId(final Object ref) {
        if (!(ref instanceof String)) {
            return null;
        }
        final String s = ((String) ref).trim();
        final int hash = s.lastIndexOf('#');
        if (hash < 0) {
            return null;
        }
        try {
            return Long.valueOf(s.substring(hash + 1));
        } catch (final NumberFormatException notAnId) {
            return null;
        }
    }

    /** The links: the edges by slug in one direction (dir=from = the forward links,
     *  dir=to = THE BACKLINKS — the by_to seek). */
    public static Map<String, Object> links(final IXdFileStorage storage, final String folder,
                                            final String slug, final String dir) throws Exception {
        final String direction = dir == null || dir.isBlank() ? "from" : dir.trim().toLowerCase(Locale.ROOT);
        if (!"from".equals(direction) && !"to".equals(direction)) {
            throw new IllegalArgumentException("dir must be 'from' or 'to', got: " + dir);
        }
        final String index = "to".equals(direction) ? "by_to" : "by_from";
        final List<Map<String, Object>> records = queryRecords(storage, folder, "TaskLinkEntry",
                index, slug);
        final Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("slug", slug);
        answer.put("dir", direction);
        answer.put("count", records.size());
        answer.put("records", records);
        return answer;
    }

    private static List<Map<String, Object>> exportRecords(final IXdFileStorage storage,
                                                           final String folder,
                                                           final String className) throws Exception {
        @SuppressWarnings("unchecked")
        final Map<String, Object> dump = XdAgentAccess.exportClass(storage, folder, className);
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> records = (List<Map<String, Object>>) dump.get("records");
        return records == null ? new ArrayList<>() : records;
    }

    private static List<Map<String, Object>> queryRecords(final IXdFileStorage storage,
                                                          final String folder, final String className,
                                                          final String index, final String value) throws Exception {
        @SuppressWarnings("unchecked")
        final Map<String, Object> found = XdAgentAccess.query(storage, folder, className,
                index, "EQUALS", value);
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> records = (List<Map<String, Object>>) found.get("records");
        return records == null ? new ArrayList<>() : records;
    }
}
