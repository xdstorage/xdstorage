package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.agent.XdAgentStore;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.utils.XdStorageObjectUtils;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * AGENTSIDECAR/MCPGATE/AGENTWRITE: the SHARED agent-access core — one implementation of
 * the trust gate, the queries, the exports, the health and the GATED WRITES that the
 * HTTP sidecar and the MCP server both serve. Read-only until a caller passes
 * writeUnlocked=true; the write path (AGENTWRITE, the gated-CRUD posture) holds the
 * invariants: the declared classes only, one transaction per operation, the audit line
 * per write, the scalar fields through the engine's setters (the indexes/the FK trees/
 * the journal stay maintained).
 */
public final class XdAgentAccess {

    private XdAgentAccess() {
    }

    // ── the trust gate ────────────────────────────────────────────────────────────────────

    /** The TRUST GATE: the class must be declared in the folder's model; a declared-but-
     *  unloadable class = the honest restart recipe, not a bare class name. */
    public static Class<?> trustedClass(final String folder, final String className)
            throws ClassNotFoundException {
        final Map<String, Object> model = XdAgentStore.describe(Paths.get(folder));
        final Object classes = model == null ? null : model.get("classes");
        if (classes instanceof List) {
            for (final Object entry : (List<?>) classes) {
                if (entry instanceof Map) {
                    final Map<?, ?> declared = (Map<?, ?>) entry;
                    final Object fqcn = declared.get("class");
                    if (className.equals(fqcn)
                            || fqcn != null && fqcn.toString().endsWith("." + className)) {
                        if (declared.get("note") != null) {
                            throw new IllegalArgumentException("the class '" + fqcn + "' is declared in"
                                    + " this base but is NOT on the sidecar's classpath — restart the"
                                    + " sidecar with the application's entity classes on it");
                        }
                        try {
                            return Class.forName(fqcn.toString());
                        } catch (final ClassNotFoundException absent) {
                            throw new IllegalArgumentException("the class '" + fqcn + "' is declared in"
                                    + " this base but is NOT on the sidecar's classpath — restart with"
                                    + " the application's entity classes on it");
                        }
                    }
                }
            }
        }
        throw new IllegalArgumentException("the class '" + className + "' is not declared in this"
                + " base's model — the trust gate opens the declared classes only"
                + (classes instanceof List ? " (declared: " + declaredNames((List<?>) classes) + ")" : ""));
    }

    private static String declaredNames(final List<?> classes) {
        final StringBuilder names = new StringBuilder();
        for (final Object entry : classes) {
            if (entry instanceof Map) {
                if (names.length() > 0) {
                    names.append(", ");
                }
                names.append(((Map<?, ?>) entry).get("class"));
            }
        }
        return names.toString();
    }

    // ── the reads ─────────────────────────────────────────────────────────────────────────

    /** The indexed search: EQUALS or IN (the comma-separated values). */
    public static Map<String, Object> query(final IXdFileStorage storage, final String folder,
                                            final String className, final String indexName,
                                            final String op, final String rawValue) {
        try {
            return queryChecked(storage, folder, className, indexName, op, rawValue);
        } catch (final Exception failure) {
            throw asRuntime(failure);
        }
    }

    private static Map<String, Object> queryChecked(final IXdFileStorage storage, final String folder,
                                                    final String className, final String indexName,
                                                    final String op, final String rawValue) throws Exception {
        final Class<?> cl = trustedClass(folder, className);
        final IXdStorageTransaction tx = storage.beginTransaction();
        try {
            final XdStorageSearchQuery query;
            if ("IN".equalsIgnoreCase(op) && rawValue.contains(",")) {
                final List<Object> values = new ArrayList<>();
                for (final String part : rawValue.split(",")) {
                    values.add(coerceIdLike(part.trim()));
                }
                query = new XdStorageSearchQuery(
                        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.IN, values), null);
            } else if ("EQUALS".equalsIgnoreCase(op)) {
                query = new XdStorageSearchQuery(
                        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS,
                                coerceIdLike(rawValue)), null);
            } else {
                throw new IllegalArgumentException("the op must be EQUALS or IN (the engine's indexed set)"
                        + ", got: " + op);
            }
            final Collection<?> found = storage.load(cl, indexName, query, tx);
            final List<Map<String, Object>> out = new ArrayList<>();
            for (final Object record : found) {
                out.add(recordMap(cl, record));
            }
            final Map<String, Object> answer = new HashMap<>();
            answer.put("class", className);
            answer.put("index", indexName);
            answer.put("op", op.toUpperCase(Locale.ROOT));
            answer.put("value", rawValue);
            answer.put("count", Long.valueOf(out.size()));
            answer.put("records", out);
            return answer;
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    /** 47 FTS: the ranked full-text search over the class's
     * {@code @XdStorageFullTextSearchField} fields (the trie, the OR default;
     * requireAllTerms = the strict AND; indexName = the FTS-index scope — the hit
     * stays only when the document matches in a field of that index, null = all).
     * Read-only: the tx rolls back. */
    public static Map<String, Object> fullTextSearch(final IXdFileStorage storage, final String folder,
                                                     final String className, final String indexName,
                                                     final String queryText,
                                                     final int limit, final boolean requireAllTerms)
            throws Exception {
        // 80 KBFRICTION F2: class=all (or omitted) = THE CROSS-CLASS UNION —
        // «find anything about X» = ONE call instead of one per FTS class. The
        // FTS-declared classes come from the model rows; each search = the proven
        // per-class path; the merge re-ranks by the SAME contract (the matched
        // count, then the exact-over-fuzzy, then the BM25) and caps at the limit;
        // every card carries its class (73's composite identity makes it exact).
        final List<String> scope = (className == null || className.isBlank()
                || "all".equalsIgnoreCase(className.trim()))
                ? ftsDeclaredClasses(folder)
                : List.of(className);
        // THE HONEST INDEX GUARD (the owner's ask 2026-12-28): an unknown index
        // name used to answer the honest-looking ZERO — the false negative the
        // agent trusts (the RAG-poisoning shape). Now: the loud refusal naming
        // the valid names; storage_api_map publishes the same names up front.
        if (indexName != null && !indexName.isBlank() && !"all".equalsIgnoreCase(indexName.trim())) {
            final java.util.Set<String> valid = new java.util.TreeSet<>();
            for (final String fqcn : scope) {
                final Object name = ftsIndexInfo(fqcn).get("index_name");
                if (name != null) {
                    valid.add(String.valueOf(name));
                }
            }
            if (!valid.isEmpty() && !valid.contains(indexName.trim())) {
                final Map<String, Object> refusal = new LinkedHashMap<>();
                refusal.put("ok", Boolean.FALSE);
                refusal.put("error", "unknown fulltext index '" + indexName.trim() + "'");
                refusal.put("valid_index_names", new ArrayList<>(valid));
                refusal.put("hint", "omit index= to search across every fulltext index,"
                        + " or pass one of the valid names (storage_api_map publishes them)");
                return refusal;
            }
        }
        if (className == null || className.isBlank() || "all".equalsIgnoreCase(className.trim())) {
            return fullTextSearchAll(storage, folder, indexName, queryText, limit, requireAllTerms);
        }
        final Map<String, Object> one =
                fullTextSearchOne(storage, folder, className, indexName, queryText, limit, requireAllTerms);
        return one;
    }

    /** The FTS index name (the annotation's index attribute) + the per-field
     *  maxChars limits of one class — the class-info read, the loadable classes
     *  only (the unknown classpath = the honest absence). Shared with the MCP
     *  storage_api_map surface. */
    static Map<String, Object> ftsIndexInfo(final String fqcn) {
        final Map<String, Object> info = new LinkedHashMap<>();
        info.put("index_name", null);
        info.put("truncated_fields", java.util.Collections.emptyMap());
        try {
            final Class<?> cl = Class.forName(fqcn);
            String name = null;
            final Map<String, Object> truncated = new LinkedHashMap<>();
            for (final io.github.xdstorage.utils.XdStorageObjectField field
                    : io.github.xdstorage.utils.XdStorageObjectUtils.getClassInfo(cl)
                    .getFtsFields().values()) {
                final io.github.xdstorage.utils.XdStorageObjectFieldInfo fi = field.getFieldInfo();
                if (name == null && fi.getFtsIndexName() != null && !fi.getFtsIndexName().isBlank()) {
                    name = fi.getFtsIndexName();
                }
                if (fi.getFtsMaxChars() > 0) {
                    truncated.put(field.getName(), Integer.valueOf(fi.getFtsMaxChars()));
                }
            }
            info.put("index_name", name);
            info.put("truncated_fields", truncated);
        } catch (final Throwable unknownClasspath) {
            // the class not on this classpath — the honest absence
        }
        return info;
    }

    /** The FTS-declared classes of the base (the model rows carrying the
     *  fulltext marker; the unknown-classpath rows skipped). */
    private static List<String> ftsDeclaredClasses(final String folder) throws Exception {
        final List<String> out = new ArrayList<>();
        final Map<String, Object> model = XdAgentStore.describe(java.nio.file.Paths.get(folder));
        if (model == null) {
            return out;
        }
        final Object classes = model.get("classes");
        if (!(classes instanceof List)) {
            return out;
        }
        for (final Object entry : (List<?>) classes) {
            if (!(entry instanceof Map)) {
                continue;
            }
            final Map<?, ?> row = (Map<?, ?>) entry;
            if (row.get("note") != null || row.get("class") == null) {
                continue;   // the unknown-classpath row
            }
            if (row.get("fulltext") != null) {
                out.add(String.valueOf(row.get("class")));
            }
        }
        return out;
    }

    /** 80 KBFRICTION F2: the cross-class union — the per-class searches, the
     *  merged re-rank, the cards carrying their class. */
    private static Map<String, Object> fullTextSearchAll(final IXdFileStorage storage, final String folder,
                                                         final String indexName,
                                                         final String queryText,
                                                         final int limit, final boolean requireAllTerms) {
        final List<Map<String, Object>> merged = new ArrayList<>();
        final List<String> searched = new ArrayList<>();
        String failure = null;
        try {
            for (final String ftsClass : ftsDeclaredClasses(folder)) {
                try {
                    final Map<String, Object> one = fullTextSearchOne(
                            storage, folder, ftsClass, indexName, queryText, limit, requireAllTerms);
                    @SuppressWarnings("unchecked")
                    final List<Map<String, Object>> hits = (List<Map<String, Object>>) one.get("hits");
                    if (hits != null && !hits.isEmpty()) {
                        searched.add(ftsClass);
                        merged.addAll(hits);
                    }
                } catch (final Exception perClassFailure) {
                    // the undeclared/foreign class on a shared model = skip loudly,
                    // never kill the union
                    failure = perClassFailure.getMessage();
                }
            }
        } catch (final Exception modelFailure) {
            throw new IllegalStateException("the cross-class search cannot read the model: "
                    + modelFailure.getMessage(), modelFailure);
        }
        // THE SAME RANK CONTRACT as the engine: the matched-word count desc, the
        // exact-over-fuzzy, the BM25 score desc
        merged.sort((x, y) -> {
            final int xCount = x.get("words") instanceof java.util.Map
                    ? ((java.util.Map<?, ?>) x.get("words")).size() : 0;
            final int yCount = y.get("words") instanceof java.util.Map
                    ? ((java.util.Map<?, ?>) y.get("words")).size() : 0;
            final int byCount = Integer.compare(yCount, xCount);
            if (byCount != 0) {
                return byCount;
            }
            final boolean xFuzzy = Boolean.TRUE.equals(x.get("fuzzy"));
            final boolean yFuzzy = Boolean.TRUE.equals(y.get("fuzzy"));
            if (xFuzzy != yFuzzy) {
                return xFuzzy ? 1 : -1;
            }
            return Double.compare(((Number) y.get("score")).doubleValue(),
                    ((Number) x.get("score")).doubleValue());
        });
        final List<Map<String, Object>> capped = merged.size() > limit
                ? merged.subList(0, limit) : merged;
        final Map<String, Object> answer = new HashMap<>();
        answer.put("class", "all");
        answer.put("searched", searched);
        answer.put("query", queryText);
        answer.put("index", indexName != null && !indexName.trim().isEmpty()
                ? indexName : "all");
        answer.put("mode", requireAllTerms ? "and" : "or");
        answer.put("total", Long.valueOf(capped.size()));
        answer.put("hits", capped);
        if (capped.isEmpty()) {
            answer.put("hint", "no matches across the FTS-declared classes"
                    + (failure == null ? "" : " (the per-class skips: " + failure + ")")
                    + " — narrow with class=<name> or check /fts-status");
        }
        return answer;
    }

    private static Map<String, Object> fullTextSearchOne(final IXdFileStorage storage, final String folder,
                                                         final String className, final String indexName,
                                                         final String queryText,
                                                         final int limit, final boolean requireAllTerms) {
        try {
            final Class<?> cl = trustedClass(folder, className);
            final IXdStorageTransaction tx = storage.beginTransaction();
            try {
                final java.util.Collection<io.github.xdstorage.fts.XdStorageStringTermsHit> hits =
                        storage.find(cl, indexName, queryText, limit, requireAllTerms, tx);
                final List<Map<String, Object>> out = new ArrayList<>();
                for (final io.github.xdstorage.fts.XdStorageStringTermsHit hit : hits) {
                    // v3 «карточка знаний» (the maintainer's format): the id, the title,
                    // the words with the per-doc counts, the tags, the sentences — the
                    // compact hit for the context-limited models (the body = NOT here;
                    // load it by the id when needed)
                    final Map<String, Object> h = new HashMap<>();
                    // 80 KBFRICTION F2: the class on EVERY card — the union answers
                    // name WHERE the match lives; the single-class answers = the
                    // same shape (one contract for the agents)
                    h.put("class", XdStorageObjectUtils.getEntityClass(hit.getObject().getClass())
                            .getSimpleName());
                    h.put("id", String.valueOf(hit.getObjectId()));
                    h.put("title", hit.getTitle());
                    h.put("words", hit.getWordCounts());
                    h.put("labels", hit.getTags());
                    h.put("sentences", hit.getSentences());
                    // phase-2: the BM25 score, the fuzzy marker, the best-field
                    h.put("score", Double.valueOf(hit.getScore()));
                    h.put("fuzzy", Boolean.valueOf(hit.isFuzzy()));
                    h.put("field", hit.getField());
                    // 74 FTSCALE L1: the honest partial-index marker — the doc's
                    // text exceeded its maxChars prefix (the mid-body matches may
                    // be missing; load the document for the full text)
                    h.put("indexedPartial", Boolean.valueOf(hit.isIndexedPartial()));
                    // 78 AGENTUX: the size signal BEFORE the read — the agent budgets
                    // the context (the user's longest note = 346K chars)
                    h.put("bodyChars", Integer.valueOf(hit.getBodyChars()));
                    h.put("matchedStems", Integer.valueOf(hit.getMatchedStems()));
                    out.add(h);
                }
                final Map<String, Object> answer = new HashMap<>();
                answer.put("class", className);
                answer.put("query", queryText);
                answer.put("index", indexName != null && !indexName.trim().isEmpty()
                        ? indexName : "all");
                answer.put("mode", requireAllTerms ? "and" : "or");
                answer.put("total", Long.valueOf(out.size()));
                answer.put("hits", out);
                // 83 AUDIT2 (the real user's findings): the OR WEAKNESS SIGNAL —
                // a multi-word query answered entirely by ONE-word matches (the
                // common-word trap: «векторный поиск эмбеддинги» → 5 hits on «поиск»)
                if (!out.isEmpty() && queryText != null && queryText.trim().contains(" ")) {
                    final String[] qWords = queryText.trim().split("\\s+");
                    boolean allSingle = true;
                    boolean anyCapped = false;
                    for (final Map<String, Object> h : out) {
                        // 83: the STEMS count (not the surface forms — one root =
                        // many forms), the engine supplies matchedStems per hit
                        final Object stems = h.get("matchedStems");
                        if (stems instanceof Number && ((Number) stems).intValue() > 1) {
                            allSingle = false;
                        }
                        final Object cappedMark = h.get("enrichmentCapped");
                        if (Boolean.TRUE.equals(h.get("indexedPartial"))
                                || Boolean.TRUE.equals(cappedMark)) {
                            anyCapped = true;
                        }
                    }
                    if (allSingle) {
                        answer.put("weakOr", Boolean.TRUE);
                        answer.put("hint", "all " + out.size() + " matches hit ONE word of "
                                + qWords.length + " — the common-word trap; use mode=and"
                                + " for the strict intersect or refine the words");
                    }
                    // 83 AUDIT2: the GIANT cards were enriched on the truncated heads
                    if (anyCapped) {
                        answer.put("note", "some hits are giant notes — their card counts"
                                + " = head-based (the first 60K chars per field); read them"
                                + " via memory_read with char_offset/char_limit windows");
                    }
                }
                if (out.isEmpty()) {
                    // 73 SEARCHFIX: the zero for the class without FTS fields names
                    // the real cause (the content lives on the owner/mirror class —
                    // e.g. DocumentEntry.searchText mirrors the paragraph bodies),
                    // not the generic spelling advice
                    final io.github.xdstorage.fts.XdStorageFullTextStatus status =
                            storage.fullTextStatus(cl);
                    if (status.getState() == io.github.xdstorage.fts.XdStorageFullTextStatus.State.MISSING
                            && status.getFields().isEmpty()) {
                        answer.put("hint", "the class carries no @XdStorageFullTextSearchField"
                                + " fields — nothing is indexed for it; the searchable text"
                                + " likely lives on the owner/mirror class (DocumentEntry"
                                + " mirrors the paragraph bodies in searchText) — check"
                                + " /fts-status per class");
                    } else {
                        answer.put("hint", "no matches — check the spelling (the stem search is"
                                + " inflection-aware, not fuzzy) and the field annotations"
                                + " (storage_fts_status)");
                    }
                }
                return answer;
            } finally {
                storage.rollbackTransaction(tx);
            }
        } catch (final Exception failure) {
            throw asRuntime(failure);
        }
    }

    /** 47 FTS: the class's full-text state (BUILT/MISSING, the fields, the doc count). */
    /** 86 VECTOR: the semantic search — the honest cards (the key, the score,
     *  the record via recordMap), never the raw vector bytes. */
    public static Map<String, Object> findNearest(final IXdFileStorage storage, final String folder,
                                                  final String className, final float[] query, final int k)
            throws Exception {
        final Class<?> cl = trustedClass(folder, className);
        final Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("class", className);
        answer.put("k", k);
        // THE READ TX (the REST-contract audit, 2026-12-28): the thread-bound
        // engine form refuses outside a transaction ("method must be executed
        // in transaction") — the /vector route answered that error for EVERY
        // call, the surface was dead on arrival. Open the read tx, call the
        // transactional form, close it honestly; the engine's named
        // XdStorageException (the missing vector index and friends) rides the
        // answer as the honest refusal, the rest propagates.
        final IXdStorageTransaction tx = storage.beginTransaction();
        try {
            final java.util.List<?> hits = storage.findNearest(cl, query, k, tx);
            final List<Object> cards = new ArrayList<>();
            for (final Object hitObject : hits) {
                final io.github.xdstorage.XdStorageVectorHit hit = (io.github.xdstorage.XdStorageVectorHit) hitObject;
                final Map<String, Object> card = new LinkedHashMap<>();
                card.put("score", Math.round(hit.getScore() * 10000) / 10000.0);
                card.put("record", recordMap(cl, hit.getObject()));
                cards.add(card);
            }
            answer.put("count", cards.size());
            answer.put("hits", cards);
            storage.commitTransaction(tx);
        } catch (final Exception vectorFailure) {
            try {
                storage.rollbackTransaction(tx);
            } catch (final RuntimeException alreadyRolledBack) {
                // the commit path already closed it
            }
            if (vectorFailure instanceof io.github.xdstorage.exceptions.XdStorageException) {
                answer.put("error", vectorFailure.getMessage());
            } else {
                throw vectorFailure;
            }
        }
        return answer;
    }

    public static Map<String, Object> fullTextStatus(final IXdFileStorage storage, final String folder,
                                                     final String className) {
        try {
            final Class<?> cl = trustedClass(folder, className);
            // THE FTS SWITCH (the collab fts-disable-switch): the disabled open
            // reports DISABLED — a different meaning from MISSING (the annotations
            // exist, the machinery is switched off); never a silent zero
            if (!storage.isFtsEnabled()) {
                final Map<String, Object> disabled = new HashMap<>();
                disabled.put("class", className);
                disabled.put("state", "DISABLED");
                disabled.put("disabled", Boolean.TRUE);
                disabled.put("fields", List.of());
                disabled.put("documentCount", Integer.valueOf(0));
                disabled.put("hint", "the full-text search is disabled on this storage"
                        + " (ftsEnabled=false in the config) — use memory_search /"
                        + " storage_query; the re-enable + fts-rebuild heals the index");
                return disabled;
            }
            final io.github.xdstorage.fts.XdStorageFullTextStatus status = storage.fullTextStatus(cl);
            final Map<String, Object> answer = new HashMap<>();
            answer.put("class", className);
            answer.put("state", status.getState().name());
            answer.put("fields", status.getFields());
            answer.put("documentCount", Integer.valueOf(status.getDocumentCount()));
            // 74 FTSCALE L1: the indexed-prefix limits (the field → maxChars) —
            // the model author sees the truncation config; empty = all unlimited
            if (!status.getTruncatedFields().isEmpty()) {
                answer.put("maxChars", status.getTruncatedFields());
            }
            if (status.getState() == io.github.xdstorage.fts.XdStorageFullTextStatus.State.MISSING
                    && status.getFields().isEmpty()) {
                answer.put("hint", "the class carries no @XdStorageFullTextSearchField fields —"
                        + " annotate a String or a String-collection field");
            }
            return answer;
        } catch (final Exception failure) {
            throw asRuntime(failure);
        }
    }

    /** Every record of the class, shallow. */
    public static Map<String, Object> exportClass(final IXdFileStorage storage, final String folder,
                                                  final String className) {
        try {
            return exportClassChecked(storage, folder, className);
        } catch (final Exception failure) {
            throw asRuntime(failure);
        }
    }

    private static Map<String, Object> exportClassChecked(final IXdFileStorage storage, final String folder,
                                                          final String className) throws Exception {
        final Class<?> cl = trustedClass(folder, className);
        final IXdStorageTransaction tx = storage.beginTransaction();
        try {
            final Collection<?> records = storage.load(cl, tx);
            final List<Map<String, Object>> out = new ArrayList<>();
            for (final Object record : records) {
                out.add(recordMap(cl, record));
            }
            final Map<String, Object> answer = new HashMap<>();
            answer.put("class", className);
            answer.put("count", Long.valueOf(out.size()));
            answer.put("records", out);
            return answer;
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    /** 47 FTS round (2026-12-17): {@code import-data} — the record-level restore of an
     *  export-data JSON into the open folder. The ids are PRESERVED (the export's id
     *  feeds the id field — the cross-references survive); every save rides the
     *  engine save path, so the FTS trie auto-embeds. The operator op (not the agent
     *  surface): the caller vouches for the folder and the payload. */
    public static Map<String, Object> importData(final IXdFileStorage storage, final String folder,
                                                 final Map<String, Object> export) {
        return importData(storage, folder, export, 50);
    }

    /** The batch form (47 FTS round, 2026-12-17): ONE transaction per batch of the
     *  records — the per-record commit cost = the bulk-restore wall (the 914-record
     *  restore at the batch 50 = minutes, at the batch 1 = ~1 s/record). The failed
     *  record aborts ITS batch; the batches after it still run; the failures land in
     *  the report (the class, the record index, the cause). */
    public static Map<String, Object> importData(final IXdFileStorage storage, final String folder,
                                                 final Map<String, Object> export, final int batchSize) {
        try {
            return importDataChecked(storage, folder, export, Math.max(1, batchSize));
        } catch (final Exception failure) {
            throw asRuntime(failure);
        }
    }

    private static Map<String, Object> importDataChecked(final IXdFileStorage storage, final String folder,
                                                         final Map<String, Object> export,
                                                         final int batchSize) throws Exception {
        final Map<String, Object> answer = new HashMap<>();
        final List<Map<String, Object>> classReports = new ArrayList<>();
        final List<Map<String, Object>> failures = new ArrayList<>();
        int total = 0;
        // TASK 16 (the rebuild round): the PARENTS import LAST — the classes carrying
        // the reference-collections cascade-upsert their children, and the children
        // must already sit in the index or the first-time insert doubles against the
        // child pass that follows. The heuristic = the List-field count (the fewer
        // lists = the earlier); the unresolvable classes ride at the end.
        final List<Map<String, Object>> orderedClasses = new ArrayList<>(castList(export.get("classes")));
        orderedClasses.sort(java.util.Comparator.comparingInt(c -> {
            try {
                final String cn = String.valueOf(((Map<?, ?>) c).get("class"));
                final Class<?> ccl = Class.forName(cn.contains(".") ? cn
                        : "io.github.xdstorage.model." + cn);
                int lists = 0;
                for (final java.lang.reflect.Field f : ccl.getDeclaredFields()) {
                    if (java.util.List.class.isAssignableFrom(f.getType())) {
                        lists++;
                    }
                }
                return lists;
            } catch (final Throwable unknownClass) {
                return 99;
            }
        }));
        for (final Map<String, Object> clazz : orderedClasses) {
            final String className = String.valueOf(clazz.get("class"));
            // THE OPERATOR OP: the MODEL trust gate deliberately BYPASSED — the restore
            // into a WIPED base is the whole point, and a wiped base declares nothing
            // (the chicken-and-egg). The payload = the operator-produced export; the
            // class resolution = the tools' classpath (the entities ship in the jar);
            // the engine's declare-on-first-save registers the classes in MODEL.yaml.
            final Class<?> cl;
            try {
                cl = Class.forName(className.contains(".")
                        ? className : "io.github.xdstorage.model." + className);
            } catch (final ClassNotFoundException absent) {
                // TASK 16 (the rebuild round): the legacy data-tree classes (the
                // task-manager's 'Task', the old short-named rows) = not on the tools'
                // classpath — skip the class LOUDLY and continue the restore; the
                // debris rows belong to the owning application, not to the base.
                final Map<String, Object> skip = new HashMap<>();
                skip.put("class", className);
                skip.put("saved", Integer.valueOf(0));
                skip.put("skipped", "the class is not on the tools' classpath");
                classReports.add(skip);
                continue;
            }
            int saved = 0;
            // the export shape: items = the records list, records = the count
            final List<Map<String, Object>> rawItems = castList(clazz.get("items"));
            // TASK 16 (the rebuild round): the snapshot export can carry the DOUBLES —
            // the same id present in the folded fragments AND in the journal appends
            // (the layers not merged at the export time; the live case: the paragraph
            // 103 doubled after the incident repairs). The fold semantics = the LAST
            // occurrence wins: dedup by the id keeping the last, count the drops.
            final Map<String, Map<String, Object>> deduped = new java.util.LinkedHashMap<>();
            int dropped = 0;
            int dedupIndex = 0;
            for (final Map<String, Object> recordMap : rawItems) {
                final Object fieldsRaw = recordMap.get("fields");
                final Map<String, Object> fieldsMap = fieldsRaw instanceof Map
                        ? (Map<String, Object>) fieldsRaw : recordMap;
                final Object idField = fieldsMap.get("id");
                String idKey = null;
                if (idField instanceof Map) {
                    final Object v = ((Map<?, ?>) idField).get("value");
                    if (v != null) {
                        idKey = String.valueOf(v);
                    }
                } else if (idField != null) {
                    idKey = String.valueOf(idField);
                }
                if (idKey == null) {
                    idKey = "#no-id-" + dedupIndex;
                }
                if (deduped.containsKey(idKey)) {
                    dropped++;
                }
                deduped.put(idKey, recordMap);
                dedupIndex++;
            }
            // the duplicated-id rows deduplicated (the last occurrence wins — the fold
            // semantics); the dropped count rides in the class report below when > 0.
            final List<Map<String, Object>> items = new ArrayList<>(deduped.values());
            IXdStorageTransaction batchTx = storage.beginTransaction();
            int inBatch = 0;
            for (int recordIndex = 0; recordIndex < items.size(); recordIndex++) {
                final Map<String, Object> recordMap = items.get(recordIndex);
                final Object record = cl.getDeclaredConstructor().newInstance();
                // THE EXPORT SHAPE (the live round 2026-12-17): the items = the
                // wrappers {recordClass, fields:{name: {type, value}|{collection:...}}}
                // — unwrap both layers; the flat {name: value} tolerated too
                final Object fieldsRaw = recordMap.get("fields");
                final Map<String, Object> fields = fieldsRaw instanceof Map
                        ? (Map<String, Object>) fieldsRaw : recordMap;
                for (final java.lang.reflect.Field f : cl.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                        continue;
                    }
                    final Object raw = unwrapExportValue(fields.get(f.getName()), storage, batchTx);
                    if (raw == null) {
                        continue;
                    }
                    final Object value = typedValue(f.getType(), raw);
                    final String cap = Character.toUpperCase(f.getName().charAt(0))
                            + f.getName().substring(1);
                    final java.lang.reflect.Method setter;
                    try {
                        setter = record.getClass().getMethod("set" + cap, f.getType());
                    } catch (final NoSuchMethodException noSetter) {
                        throw new IllegalArgumentException("import-data: no setter set" + cap
                                + " on " + cl.getSimpleName() + " — the entity contract"
                                + " (the getter/setter pairs) is broken");
                    }
                    try {
                        setter.invoke(record, value);
                    } catch (final IllegalArgumentException typeMismatch) {
                        throw new IllegalArgumentException("field '" + f.getName()
                                + "' (" + f.getType().getSimpleName() + ") rejected value of "
                                + (value == null ? "null" : value.getClass().getName())
                                + " = " + String.valueOf(value).substring(0,
                                Math.min(60, String.valueOf(value).length())), typeMismatch);
                    }
                }
                try {
                    // THE PARAGRAPH CONTENT-COLLISION GUARD (the collab design
                    // kb-paragraph-hash-design, slice 1): the import = the only flow
                    // that deliberately writes paragraphs at explicit ids — the
                    // collision replay surface of the 26.12 allocator wound. The
                    // occupied id + the different content = the loud refusal in the
                    // report; the equal content = the idempotent skip (the restore
                    // re-run is safe); the unhashed records = the full-content
                    // comparison fallback.
                    if (record instanceof io.github.xdstorage.model.DocumentParagraphEntry) {
                        final io.github.xdstorage.model.DocumentParagraphEntry incoming =
                                (io.github.xdstorage.model.DocumentParagraphEntry) record;
                        final Object incomingId = incoming.getId();
                        if (incomingId != null && storage.has(cl, incomingId)) {
                            final Object existing = storage.load(cl, incomingId);
                            try {
                                // THE GUARD VERDICT: the silent return = the identical
                                // duplicate — the idempotent replay, the save SKIPS (the
                                // engine's insert honestly refuses the occupied id; the
                                // re-run of the same restore = the no-op, not a failure)
                                XdParagraphHashGuard.checkContentCollision(
                                        (io.github.xdstorage.model.DocumentParagraphEntry) existing,
                                        incoming);
                                continue;
                            } catch (final IllegalArgumentException collision) {
                                final Map<String, Object> refusal = new HashMap<>();
                                refusal.put("class", className);
                                refusal.put("recordIndex", recordIndex);
                                refusal.put("cause", collision.getMessage());
                                failures.add(refusal);
                                continue;   // the batch untouched — the refusal is per-record
                            }
                        }
                    }
                    storage.save(record);
                    saved++;
                    inBatch++;
                    if (inBatch >= batchSize) {
                        storage.commitTransaction(batchTx);
                        batchTx = storage.beginTransaction();
                        inBatch = 0;
                    }
                } catch (final Exception saveFailure) {
                    // the failed record aborts ITS batch (the honest restore: the
                    // caller sees the class, the record index and the cause; the
                    // batches after it still run)
                    storage.rollbackTransaction(batchTx);
                    batchTx = storage.beginTransaction();
                    inBatch = 0;
                    final Map<String, Object> failure = new HashMap<>();
                    failure.put("class", className);
                    failure.put("recordIndex", Integer.valueOf(recordIndex));
                    failure.put("cause", String.valueOf(saveFailure.getMessage()));
                    failures.add(failure);
                }
            }
            if (inBatch > 0) {
                storage.commitTransaction(batchTx);
            } else {
                storage.rollbackTransaction(batchTx);
            }
            total += saved;
            final Map<String, Object> report = new HashMap<>();
            report.put("class", className);
            report.put("saved", Integer.valueOf(saved));
            classReports.add(report);
        }
        answer.put("folder", folder);
        answer.put("total", Integer.valueOf(total));
        answer.put("classes", classReports);
        answer.put("failures", failures);
        return answer;
    }

    /** The export-value unwrap: {type, value} → the value; {collection:{items:[{value}]}}
     *  → the list of the values; {reference:{class, objectId}} → THE LOADED TARGET
     *  INSTANCE when the target already sits in the base (the parent-last import
     *  guarantees the children land first — the loaded full record keeps the
     *  cascade's re-save a harmless no-op; the bare id-only instance used to
     *  OVERWRITE the imported child records through the cascade — the rebuild
     *  incident 2026-12-31: the paragraph bodies lost); the target absent = the
     *  bare instance (the engine resolves at the commit); the flat form passes
     *  through. */
    private static Object unwrapExportValue(final Object raw, final IXdFileStorage storage,
                                            final IXdStorageTransaction tx) {
        if (!(raw instanceof Map)) {
            return raw;
        }
        final Map<?, ?> m = (Map<?, ?>) raw;
        if (m.containsKey("collection")) {
            final Object coll = m.get("collection");
            final Object items = coll instanceof Map ? ((Map<?, ?>) coll).get("items") : null;
            final List<Object> out = new ArrayList<>();
            if (items instanceof List) {
                for (final Object item : (List<?>) items) {
                    if (item instanceof Map && ((Map<?, ?>) item).containsKey("value")) {
                        // the recursive unwrap: the collection item's value can be a
                        // {reference:...} shape itself (the DocumentEntry.paragraphs =
                        // the reference list to DocumentParagraphEntry) — the flat
                        // pass-through handed the raw Maps to the engine and the save
                        // refused them («a collection where an entity was expected»).
                        out.add(unwrapExportValue(((Map<?, ?>) item).get("value"), storage, tx));
                    }
                }
            }
            return out;
        }
        if (m.containsKey("reference")) {
            // TASK 16 (the import-data reference support): the senior-java rebuild
            // round — every DocumentEntry carries the project reference; without
            // this branch the whole restore refused.
            final Object spec = m.get("reference");
            if (spec instanceof Map) {
                final Map<?, ?> ref = (Map<?, ?>) spec;
                try {
                    final String refClassName = String.valueOf(ref.get("class"));
                    final Class<?> refClass = Class.forName(refClassName.contains(".")
                            ? refClassName : "io.github.xdstorage.model." + refClassName);
                    final Object instance = refClass.getDeclaredConstructor().newInstance();
                    java.lang.reflect.Field idField = null;
                    for (final java.lang.reflect.Field rf : refClass.getDeclaredFields()) {
                        if (rf.isAnnotationPresent(io.github.xdstorage.annotations.XdStorageObjectId.class)) {
                            rf.setAccessible(true);
                            rf.set(instance, typedValue(rf.getType(), ref.get("objectId")));
                            idField = rf;
                        }
                    }
                    // THE PARITY LOAD (the rebuild incident fix): the reference to
                    // the ALREADY-IMPORTED record = the full loaded instance — the
                    // cascade's re-save overwrites the child with the SAME data (the
                    // no-op), never with the bare shell. The load rides the current
                    // import tx; the not-yet-imported target = the bare instance
                    // (the engine resolves it at the commit as before).
                    if (idField != null) {
                        try {
                            final Object existing = storage.load(refClass, idField.get(instance), tx);
                            if (existing != null) {
                                return existing;
                            }
                        } catch (final Exception loadFailure) {
                            // the not-declared/not-yet-saved target — the bare fallback
                        }
                    }
                    return instance;
                } catch (final Exception referenceFailure) {
                    throw new IllegalArgumentException("import-data: the unsupported reference '"
                            + ref.get("class") + "': " + referenceFailure.getMessage(), referenceFailure);
                }
            }
            return raw;
        }
        if (m.containsKey("value")) {
            return m.get("value");
        }
        return raw;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> castList(final Object value) {
        return value instanceof List ? (List<Map<String, Object>>) value
                : java.util.Collections.<Map<String, Object>>emptyList();
    }

    /** The export-map value → the typed field value (the scalars native, the
     *  temporals parsed from the ISO strings, the enums by name, the lists of
     *  strings copied; the references = out of scope — the import refuses loudly). */
    private static Object typedValue(final Class<?> type, final Object raw) {
        if (raw == null) {
            return null;
        }
        if (type.isInstance(raw)) {
            // TASK 16 (the import-data reference support): the prebuilt reference
            // instance from the unwrap's {reference:{class, objectId}} branch passes
            // through untouched — the engine resolves it by the id at the commit.
            return raw;
        }
        // TASK 17 C2 (the restore-drill finding 2026-12-29): the export-data
        // reference STRINGS — "Class#id" (the shallow render of a typed
        // reference). The field's own type = the reference target: build the
        // instance + the id set, the same contract as the {reference:{...}}
        // branch. The strings/enums/java.* = excluded (they cannot be
        // references).
        if (raw instanceof String && raw.toString().contains("#")
                && !type.isAssignableFrom(String.class) && !type.isEnum()
                && !type.getName().startsWith("java.")
                && !type.getName().startsWith("javax.")) {
            final String value = raw.toString();
            final int sep = value.indexOf('#');
            final String idPart = value.substring(sep + 1);
            try {
                final Object instance = type.getDeclaredConstructor().newInstance();
                for (final java.lang.reflect.Field rf : type.getDeclaredFields()) {
                    if (rf.isAnnotationPresent(io.github.xdstorage.annotations.XdStorageObjectId.class)) {
                        rf.setAccessible(true);
                        rf.set(instance, typedValue(rf.getType(), idPart));
                    }
                }
                return instance;
            } catch (final Exception referenceStringFailure) {
                throw new IllegalArgumentException("import-data: the unsupported"
                        + " reference value '" + value + "' for " + type.getSimpleName()
                        + ": " + referenceStringFailure.getMessage(),
                        referenceStringFailure);
            }
        }
        if (type == String.class) {
            return String.valueOf(raw);
        }
        if (type == Long.class || type == long.class) {
            // the export renders the scalars as the strings — accept both
            return raw instanceof Number ? ((Number) raw).longValue()
                    : Long.valueOf(String.valueOf(raw));
        }
        if (type == Integer.class || type == int.class) {
            return raw instanceof Number ? ((Number) raw).intValue()
                    : Integer.valueOf(String.valueOf(raw));
        }
        if (type == Boolean.class || type == boolean.class) {
            // THE STRING FIX (the C2 restore drill 2026-12-29): the export-data
            // values = the fragment strings — the raw "true" passed the setter
            // invoke as the String = the argument type mismatch (the boolean
            // field). Parse like the Long/Integer branches do.
            return raw instanceof Boolean ? (Boolean) raw
                    : Boolean.valueOf(String.valueOf(raw));
        }
        if (type == java.time.LocalDateTime.class) {
            return java.time.LocalDateTime.parse(String.valueOf(raw));
        }
        if (type == java.time.LocalDate.class) {
            return java.time.LocalDate.parse(String.valueOf(raw));
        }
        if (type.isEnum()) {
            @SuppressWarnings({"unchecked", "rawtypes"})
            final Object value = Enum.valueOf((Class<? extends Enum>) type, String.valueOf(raw));
            return value;
        }
        if (java.util.List.class.isAssignableFrom(type)) {
            final List<String> out = new ArrayList<>();
            for (final Object item : (java.util.Collection<?>) raw) {
                out.add(String.valueOf(item));
            }
            return out;
        }
        throw new IllegalArgumentException("import-data: the unsupported field type "
                + type.getName() + " (the value " + raw + ") — the references go through"
                + " the application's write sequences");
    }

    // ── the gated writes (AGENTWRITE, the gated-CRUD posture) ─────────────────────────────

    /**
     * One gated write: save (id ignored — the engine generates), update, delete. The
     * scalars only (the references/collections go through the application's write
     * sequences); one transaction per operation; the audit line to stdout.
     *
     * @param fields the field-name → value map (the update/save); ignored by delete
     * @return the result map (the ok, the op, the class, the id)
     */
    public static Map<String, Object> write(final IXdFileStorage storage, final String folder,
                                            final String op, final String className, final Object id,
                                            final Map<String, Object> fields) {
        return write(storage, folder, op, className, id, fields, null);
    }

    /** The CAS-guard variant (task 2.4.0/13): the guardArg = the {field: expectedValue}
     *  map — the update applies only if the guarded fields still hold the expected
     *  values; otherwise the honest refusal (the caller re-reads and re-decides). */
    public static Map<String, Object> write(final IXdFileStorage storage, final String folder,
                                            final String op, final String className, final Object id,
                                            final Map<String, Object> fields, final Object guardArg) {
        try {
            return writeChecked(storage, folder, op, className, id, fields, guardArg);
        } catch (final Exception failure) {
            throw asRuntime(failure);
        }
    }

    private static Map<String, Object> writeChecked(final IXdFileStorage storage, final String folder,
                                                    final String op, final String className, final Object id,
                                                    final Map<String, Object> fields,
                                                    final Object guardArg) throws Exception {
        final Class<?> cl = trustedClass(folder, className);
        final String normalized = op.toLowerCase(Locale.ROOT);
        final Map<String, Object> answer = new HashMap<>();
        final IXdStorageTransaction tx = storage.beginTransaction();
        try {
            if ("save".equals(normalized) || "create".equals(normalized)) {
                // THE EMPTY-SAVE GUARD: a flat/empty payload (the model omitting the
                // fields wrapper) silently created slug-less empty records — refuse
                // loudly instead; the caller re-sends with the fields wrapper.
                // The identity contract is PER CLASS: the notes carry the slug (or the
                // title), the tasks the slug — and the LINKS have no slug of their
                // own: their identity = the from/to slug PAIR (the class-blind guard
                // blocked the legitimate edge saves — found live 2026-12-14 when the
                // task-graph projection re-imported a new edge).
                // the guard body moved to the shared requireIdentity (SIDEBATCH 45:
                // the batch path rides the SAME per-record guard, the messages byte-equal)
                requireIdentity(cl, fields);
                final Object record = cl.getDeclaredConstructor().newInstance();
                applyFields(cl, record, fields);
                // THE EXPLICIT-ID HONORING (the storage-engineer's report, 2026-12-17):
                // the save previously IGNORED the id param always — on the
                // import-restored bases (the occupied 1..N without the Hi-Lo
                // bookkeeping) the auto-allocation = the collision wall. Now: the
                // id passed and non-zero = SET on the record (the engine preserves
                // the app-set ids); the id zero/absent = the engine allocation
                // (the collision-aware since this round).
                if (id != null) {
                    final Object coerced = coerceTo(modelIdField(cl).getType(), String.valueOf(id));
                    final boolean zero = coerced instanceof Number && ((Number) coerced).longValue() == 0L;
                    if (!zero) {
                        final java.lang.reflect.Field f = modelIdField(cl);
                        f.setAccessible(true);
                        f.set(record, coerced);
                    }
                }
                storage.save(record, tx);
                storage.commitTransaction(tx);
                final Object newId = readId(cl, record);
                audit(normalized, className, newId, fields.size());
                answer.put("ok", Boolean.TRUE);
                answer.put("op", normalized);
                answer.put("class", className);
                answer.put("id", newId);
                return answer;
            }
            final Field idField = modelIdField(cl);
            final Object key = coerceTo(idField.getType(), String.valueOf(id));
            final Object record = storage.load(cl, key, tx);
            if (record == null) {
                storage.rollbackTransaction(tx);
                throw new IllegalArgumentException("no " + cl.getSimpleName() + " with id " + id);
            }
            if ("update".equals(normalized)) {
                // THE CAS GUARD (task 2.4.0/13, the field proof: the double/triple
                // claim): the optional {"guard": {field: expectedValue}} — the
                // update applies ONLY if every guarded field still holds the
                // expected value; otherwise the honest refusal (the caller
                // re-reads and re-decides). The check = INSIDE the same tx as
                // the apply — the race-free claim pattern.
                final Object guardArgLocal = guardArg;
                if (guardArgLocal instanceof Map) {
                    @SuppressWarnings("unchecked")
                    final Map<String, Object> guard = (Map<String, Object>) guardArgLocal;
                    for (final Map.Entry<String, Object> g : guard.entrySet()) {
                        final String cap = Character.toUpperCase(g.getKey().charAt(0))
                                + g.getKey().substring(1);
                        Object current;
                        try {
                            current = cl.getMethod("get" + cap).invoke(record);
                        } catch (final Exception noGetter) {
                            current = null;
                        }
                        final String currentStr = String.valueOf(current);
                        final String expectedStr = String.valueOf(g.getValue());
                        // THE LIST-AWARE SEMANTICS (the claim pattern): the
                        // collection field matches when it CONTAINS the expected
                        // value (the labels = the claim tags); the scalar = equals
                        final boolean listMatch = current instanceof java.util.List
                                && ((java.util.List<?>) current).contains(expectedStr);
                        if (!listMatch && !currentStr.equals(expectedStr)) {
                            final Map<String, Object> refusal = new java.util.LinkedHashMap<>();
                            refusal.put("ok", Boolean.FALSE);
                            refusal.put("op", "update");
                            refusal.put("class", className);
                            refusal.put("id", key);
                            refusal.put("guard-mismatch", g.getKey());
                            refusal.put("expected", expectedStr);
                            refusal.put("current", currentStr);
                            refusal.put("hint", "the guarded field changed — re-read and re-decide "
                                    + "(the CAS pattern; the retry with the fresh guard or the abandon)");
                            return refusal;
                        }
                    }
                }
                // W1 (task 2.4.0/11): the loaded instance = the record cache's
                // canonical share — mutating it in place poisons the engine's FTS
                // before-image (the diff retraction reads the committed state
                // through the same cache and sees the already-mutated object, so
                // the replaced terms never retract and stay searchable). The
                // defensive copy = the no-arg ctor + the scalar getter/setter walk
                // (the id carries over; the collections stay shared — the field
                // application REPLACES them, no shared mutation).
                final Object writable = copyRecord(cl, record);
                applyFields(cl, writable, fields);
                storage.update(writable, tx);
                storage.commitTransaction(tx);
                audit(normalized, className, key, fields.size());
            } else if ("delete".equals(normalized)) {
                storage.delete(record, tx);
                storage.commitTransaction(tx);
                audit("delete", className, key, 0);
            } else {
                storage.rollbackTransaction(tx);
                throw new IllegalArgumentException("the op must be save, update or delete, got: " + op);
            }
            answer.put("ok", Boolean.TRUE);
            answer.put("op", normalized);
            answer.put("class", className);
            answer.put("id", key);
            return answer;
        } catch (final Exception writeFailure) {
            try {
                storage.rollbackTransaction(tx);
            } catch (final RuntimeException alreadyRolledBack) {
                // the commit path already closed it
            }
            throw writeFailure;
        }
    }

    /**
     * SIDEBATCH 45: the batch save — the WHOLE records array = ONE engine
     * transaction through the deferred-index batch save (the A-6 path, docs/tasks/
     * 2.3.0/12: the data lands, the search indexes build ONCE for the batch — the
     * per-index lock hoisted out of the loop). THE ALL-OR-NOTHING CONTRACT: the
     * whole batch commits or the whole batch refuses (the engine's deferred-mode
     * granularity — an in-batch unique duplicate vetoes ALL, the honest refusal
     * names the index and the value). The single-record shape stays in
     * {@link #write}; the per-record identity guard = the single path's rules.
     *
     * @param records one field-name → value map per record (an optional "id" key
     *                honors the explicit id like the single path's id param)
     * @return the result map (the ok, the op, the class, the saved, the ids, the tookMs)
     */
    public static Map<String, Object> writeBatch(final IXdFileStorage storage, final String folder,
                                                 final String className,
                                                 final List<Map<String, Object>> records) {
        try {
            return writeBatchChecked(storage, folder, className, records);
        } catch (final Exception failure) {
            throw asRuntime(failure);
        }
    }

    private static Map<String, Object> writeBatchChecked(final IXdFileStorage storage, final String folder,
                                                         final String className,
                                                         final List<Map<String, Object>> records)
            throws Exception {
        final Class<?> cl = trustedClass(folder, className);
        if (records == null || records.isEmpty()) {
            throw new IllegalArgumentException("the batch needs a non-empty 'records' array");
        }
        final long started = System.nanoTime();
        final List<Object> built = new ArrayList<Object>(records.size());
        final IXdStorageTransaction tx = storage.beginTransaction();
        try {
            for (int i = 0; i < records.size(); i++) {
                final Map<String, Object> fields = records.get(i);
                // the per-record identity guard (the single path's rules, the same
                // messages) — a flat/empty record refuses the WHOLE batch loudly
                requireIdentity(cl, fields);
                final Object record = cl.getDeclaredConstructor().newInstance();
                applyFields(cl, record, fields);
                built.add(record);
            }
            storage.save(built, tx, true);
            storage.commitTransaction(tx);
            final List<Object> ids = new ArrayList<Object>(built.size());
            for (final Object record : built) {
                ids.add(readId(cl, record));
            }
            final long tookMs = (System.nanoTime() - started) / 1_000_000L;
            // THE BATCH AUDIT: one line per batch naming the count (the prompt's shape)
            System.err.println("[agent-write] batch save: " + built.size() + " records of "
                    + className + " (" + tookMs + "ms)");
            final Map<String, Object> answer = new HashMap<>();
            answer.put("ok", Boolean.TRUE);
            answer.put("op", "save");
            answer.put("class", className);
            answer.put("saved", Integer.valueOf(built.size()));
            answer.put("ids", ids);
            answer.put("tookMs", Long.valueOf(tookMs));
            return answer;
        } catch (final Exception batchFailure) {
            try {
                storage.rollbackTransaction(tx);
            } catch (final RuntimeException alreadyRolledBack) {
                // the commit path already closed it
            }
            throw batchFailure;
        }
    }

    /**
     * THE EMPTY-SAVE GUARD (the shared identity contract): a flat/empty payload
     * (the model omitting the fields wrapper) silently created slug-less empty
     * records — refuse loudly instead; the caller re-sends with the fields wrapper.
     * The identity contract is PER CLASS: the notes carry the slug (or the title),
     * the tasks the slug — and the LINKS have no slug of their own: their identity
     * = the from/to slug PAIR (the class-blind guard blocked the legitimate edge
     * saves — found live 2026-12-14 when the task-graph projection re-imported a
     * new edge). The batch path (SIDEBATCH 45) rides the same guard per record.
     */
    private static void requireIdentity(final Class<?> cl, final Map<String, Object> fields) {
        final boolean taskLink = cl.getSimpleName().startsWith("TaskLink");
        final boolean identityPresent = taskLink
                ? (fields != null && fields.containsKey("fromSlug") && fields.containsKey("toSlug"))
                : (fields != null && (fields.containsKey("slug") || fields.containsKey("title")));
        if (fields == null || fields.isEmpty() || !identityPresent) {
            throw new IllegalArgumentException(taskLink
                    ? "the " + cl.getSimpleName() + " save needs the fields wrapper with the fromSlug"
                      + " and toSlug pair — the empty/flat payload refuses: {\"op\":\"save\",\"fields\":"
                      + "{\"fromSlug\":..., \"toSlug\":..., ...}}"
                    : "the save needs the fields wrapper"
                    + " with at least the slug (or title) — the empty/flat payload"
                    + " refuses: {\"op\":\"save\",\"fields\":{\"slug\":..., ...}}");
        }
    }

    /** The W1 defensive copy (task 2.4.0/11): the no-arg constructor + the scalar
     *  getter/setter walk over the model's declared fields. The id carries over
     *  (unlike the PoJoCloner's deferred-id contract); the collections stay
     *  shared — the callers REPLACE them, never mutate in place. */
    private static Object copyRecord(final Class<?> cl, final Object src) throws Exception {
        final Object copy = cl.getDeclaredConstructor().newInstance();
        for (final java.lang.reflect.Field f : cl.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                continue;
            }
            final String cap = Character.toUpperCase(f.getName().charAt(0)) + f.getName().substring(1);
            Object value;
            try {
                value = cl.getMethod("get" + cap).invoke(src);
            } catch (final Exception noGetter) {
                try {
                    value = cl.getMethod("is" + cap).invoke(src);
                } catch (final Exception noIs) {
                    continue;
                }
            }
            try {
                cl.getMethod("set" + cap, f.getType()).invoke(copy, value);
            } catch (final Exception noSetter) {
                // the read-only derived field — skips honestly
            }
        }
        return copy;
    }

    private static void applyFields(final Class<?> cl, final Object record,
                                    final Map<String, Object> fields) throws Exception {
        for (final Map.Entry<String, Object> entry : fields.entrySet()) {
            // THE STRING-LIST FIELDS (e.g. the tags) = the documented exception to the
            // scalars-only contract: the CSV string parses into the list, the setter
            // is invoked (the wrapper's override wins). The other collections and the
            // references still refuse — their maintenance = the application's sequences.
            final Field listField = stringListField(cl, entry.getKey());
            if (listField != null) {
                // QWENFIXES #1 (kb-improvements-proposal-qwen id=2008): the JSON ARRAY
                // caller was stringified — the value.toString() carried the BRACKETS
                // into the split and the labels grew "[machineobj"/"state]" artifacts
                // (three hits in one QWEN session). The List passes element-wise; the
                // String stays the documented CSV canon.
                final List<String> values = new ArrayList<>();
                if (entry.getValue() instanceof List) {
                    for (final Object element : (List<?>) entry.getValue()) {
                        if (element != null && !String.valueOf(element).isBlank()) {
                            values.add(String.valueOf(element).trim());
                        }
                    }
                } else {
                    for (final String part : String.valueOf(entry.getValue()).split(",")) {
                        if (!part.isBlank()) {
                            values.add(part.trim());
                        }
                    }
                }
                final String cap = Character.toUpperCase(listField.getName().charAt(0))
                        + listField.getName().substring(1);
                final Method setter = record.getClass().getMethod("set" + cap, List.class);
                setter.invoke(record, values);
                continue;
            }
            final Field f = scalarField(cl, entry.getKey());
            if (f == null) {
                throw new IllegalArgumentException("no scalar field '" + entry.getKey() + "' on "
                        + cl.getSimpleName() + " — the references/collections go through the"
                        + " application's write sequences");
            }
            final Object value = coerceTo(f.getType(), String.valueOf(entry.getValue()));
            final String cap = Character.toUpperCase(f.getName().charAt(0)) + f.getName().substring(1);
            final Method setter = record.getClass().getMethod("set" + cap, f.getType());
            setter.invoke(record, value);
        }
    }

    /** The public List-of-String field by name (the tags write path), else null. */
    private static Field stringListField(final Class<?> cl, final String name) {
        for (final Field f : cl.getDeclaredFields()) {
            if (f.getName().equals(name) && f.getType() == List.class) {
                f.setAccessible(true);
                return f;
            }
        }
        return null;
    }

    private static Field scalarField(final Class<?> cl, final String name) {
        for (final Field f : cl.getDeclaredFields()) {
            if (!f.getName().equals(name)) {
                continue;
            }
            final Class<?> t = f.getType();
            final boolean scalar = t.isPrimitive() || String.class == t || Number.class.isAssignableFrom(t)
                    || t == Boolean.class || t.isEnum()
                    || t == java.time.LocalDate.class || t == java.time.LocalDateTime.class;
            if (!scalar) {
                return null;
            }
            f.setAccessible(true);
            return f;
        }
        return null;
    }

    /** The JSON-supplied string coerced to the field's declared type. */
    private static Object coerceTo(final Class<?> type, final String raw) {
        if (type == String.class) {
            return raw;
        }
        if (type == Long.class || type == long.class) {
            return Long.valueOf(raw);
        }
        if (type == Integer.class || type == int.class) {
            return Integer.valueOf(raw);
        }
        if (type == Boolean.class || type == boolean.class) {
            return Boolean.valueOf(raw);
        }
        if (type.isEnum()) {
            for (final Object constant : type.getEnumConstants()) {
                if (String.valueOf(constant).equalsIgnoreCase(raw)) {
                    return constant;
                }
            }
            throw new IllegalArgumentException("no such " + type.getSimpleName() + " value: " + raw);
        }
        if (type == java.time.LocalDate.class) {
            return java.time.LocalDate.parse(raw);
        }
        if (type == java.time.LocalDateTime.class) {
            return java.time.LocalDateTime.parse(raw);
        }
        return raw;
    }

    private static Field modelIdField(final Class<?> cl) {
        for (final Field f : cl.getDeclaredFields()) {
            for (final java.lang.annotation.Annotation a : f.getAnnotations()) {
                if (a.annotationType().getSimpleName().equals("XdStorageObjectId")) {
                    f.setAccessible(true);
                    return f;
                }
            }
        }
        return null;
    }

    private static Object readId(final Class<?> cl, final Object record) {
        final Field f = modelIdField(cl);
        try {
            return f == null ? null : f.get(record);
        } catch (final IllegalAccessException inaccessible) {
            return null;
        }
    }

    private static RuntimeException asRuntime(final Exception failure) {
        if (failure instanceof RuntimeException) {
            return (RuntimeException) failure;
        }
        return new IllegalStateException(failure.getMessage(), failure);
    }

    private static void audit(final String op, final String className, final Object id, final int fieldCount) {
        System.err.println("[agent-write] " + op + " " + className + " id=" + id
                + (fieldCount > 0 ? " (" + fieldCount + " field(s))" : ""));
    }

    // ── the shared record rendering ───────────────────────────────────────────────────────

    /** The record's fields as a map. THE FIELD NAMES come from the MODEL class — the loaded
     *  record's own class is the engine's RUNTIME WRAPPER whose declared fields are its
     *  internals; the VALUES read through the getters (the wrapper's delegating overrides).
     *  The references render shallow as Class#id — the records stay token-cheap. */
    /**
     * TAGS (AGENT-MEMORY v2): the orientation map — every distinct tag of the class's
     * records with its count, sorted by the count desc. The model's map of the
     * territory: ~20 lines instead of the whole memory.
     */
    public static Map<String, Object> labelMap(final IXdFileStorage storage, final String folder,
                                             final String className) throws Exception {
        final Class<?> cl = trustedClass(folder, className);
        final IXdStorageTransaction tx = storage.beginTransaction();
        try {
            final Map<String, Integer> counts = new java.util.TreeMap<>();
            for (final Object record : storage.load(cl, tx)) {
                for (final Object tag : tagsOf(record)) {
                    counts.merge(String.valueOf(tag), Integer.valueOf(1), Integer::sum);
                }
            }
            final Map<String, Object> answer = new HashMap<>();
            answer.put("class", className);
            answer.put("total", Long.valueOf(counts.values().stream().mapToInt(Integer::intValue).sum()));
            answer.put("labels", counts);
            return answer;
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    /** The TAG-FILTERED read: the records carrying ANY of the requested tags (the ANY
     *  semantics; the ALL = the client-side narrowing). The scan — the honest plan
     *  at the memory scale. */
    public static Map<String, Object> queryByLabels(final IXdFileStorage storage, final String folder,
                                                  final String className, final String labelsCsv) throws Exception {
        final Class<?> cl = trustedClass(folder, className);
        final List<String> wanted = new ArrayList<>();
        for (final String tag : labelsCsv.split(",")) {
            if (!tag.isBlank()) {
                wanted.add(tag.trim().toLowerCase(java.util.Locale.ROOT));
            }
        }
        final IXdStorageTransaction tx = storage.beginTransaction();
        try {
            final List<Map<String, Object>> out = new ArrayList<>();
            for (final Object record : storage.load(cl, tx)) {
                final List<String> recordTags = tagsOf(record);
                boolean any = false;
                for (final String wantedTag : wanted) {
                    for (final String recordTag : recordTags) {
                        if (recordTag.toLowerCase(java.util.Locale.ROOT).contains(wantedTag.toLowerCase(
                                java.util.Locale.ROOT))) {
                            any = true;
                            break;
                        }
                    }
                }
                if (any) {
                    out.add(recordMap(cl, record));
                }
            }
            final Map<String, Object> answer = new HashMap<>();
            answer.put("class", className);
            answer.put("labels", wanted);
            answer.put("count", Long.valueOf(out.size()));
            answer.put("records", out);
            return answer;
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    /** The record's tags: the RESOLVED Tag objects if hydrated, else the STORED NAMES —
     *  the direct session lesson: the search-loaded records carry the unresolved
     *  shells, the tagNames are always present. TWO SCHEMAS: the resolved-object
     *  schema keeps the names behind getTagNames(); the flat string-list schema
     *  (MemoryEntry v2) stores the names directly in tags (getTags() → List&lt;String&gt;) —
     *  the fallback reads them only when every element is a String (the resolved
     *  Tag shells are useless as names). */
    private static List<String> tagsOf(final Object record) {
        try {
            final Method names = record.getClass().getMethod("getTagNames");
            final Object value = names.invoke(record);
            return value instanceof List ? (List<String>) value : java.util.Collections.emptyList();
        } catch (final Exception noNames) {
            try {
                final Method tags = record.getClass().getMethod("getTags");
                final Object value = tags.invoke(record);
                if (value instanceof List) {
                    return stringItems(value);
                }
            } catch (final Exception noTags) {
                // the KB model (60-KBMCP): the facets live in the LABELS field —
                // the same extractor answers the orientation map over the documents
                try {
                    final Method labels = record.getClass().getMethod("getLabels");
                    final Object value = labels.invoke(record);
                    if (value instanceof List) {
                        return stringItems(value);
                    }
                } catch (final Exception noLabels) {
                    // none of the schemas — no tags
                }
            }
            return java.util.Collections.emptyList();
        }
    }

    /** The String-only list extraction (the non-String item = the empty answer —
     *  the resolved-object shells are not the truth, the stored names are). */
    private static List<String> stringItems(final Object value) {
        final List<String> names = new ArrayList<>();
        for (final Object item : (List<?>) value) {
            if (!(item instanceof String)) {
                return java.util.Collections.emptyList();
            }
            names.add((String) item);
        }
        return names;
    }

    /** QWENFIXES #10/A (69 COMMONPROJECT): THE SMALL-CLASS LIST — all the records of
     *  a class, the shallow maps, no pagination. For the reference/dictionary classes
     *  (ProjectEntry, SkillEntry — the units of records). The cap guards the big
     *  classes: >cap = truncated + the flag (use /search or /range for those). */
    public static Map<String, Object> listClass(final IXdFileStorage storage, final String folder,
                                                final String className, final int cap) throws Exception {
        final Class<?> cl = trustedClass(folder, className);
        final List<Map<String, Object>> records = new ArrayList<>();
        boolean truncated = false;
        final IXdStorageTransaction tx = storage.beginTransaction();
        try {
            for (final Object record : storage.load(cl, tx)) {
                if (records.size() >= cap) {
                    truncated = true;
                    break;
                }
                records.add(recordMap(cl, record));
            }
        } finally {
            tx.commit();
        }
        final Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("class", className);
        answer.put("count", records.size());
        answer.put("records", records);
        if (truncated) {
            answer.put("truncated", Boolean.TRUE);
            answer.put("hint", "the class holds more than " + cap + " records — use /search or /range");
        }
        return answer;
    }

    public static Map<String, Object> recordMap(final Class<?> modelClass, final Object record) {
        final Map<String, Object> map = new HashMap<>();
        for (final Field f : modelClass.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                continue;
            }
            // THE SEARCH MIRROR IS NOT FOR THE ANSWERS (2026-12-20, the UX-probe
            // finding): searchText = the service-layer duplicate of the bodies — the
            // shallow renders carry the description/labels/paragraphs; the mirror in
            // the answers would double every response's size (the live probe: a
            // tag search answered 55KB instead of ~6KB).
            if (f.getName().equals("searchText")) {
                continue;
            }
            final String cap = Character.toUpperCase(f.getName().charAt(0)) + f.getName().substring(1);
            Object value;
            // THE TAGS FIELD: the resolved Tag objects render as the empty shells on the
            // non-hydrated reads — the STORED NAMES are the truth (getTagNames for the
            // resolved-object schema, the string-list tags for MemoryEntry v2)
            if (f.getName().equals("labels")) {
                value = tagsOf(record);
            } else {
                try {
                    value = record.getClass().getMethod("get" + cap).invoke(record);
                } catch (final Exception noGetter) {
                    try {
                        value = record.getClass().getMethod("is" + cap).invoke(record);
                    } catch (final Exception noIs) {
                        value = null;
                    }
                }
            }
            map.put(f.getName(), renderShallow(value));
        }
        return map;
    }

    private static Object renderShallow(final Object value) {
        if (value == null || value instanceof String || value instanceof Number
                || value instanceof Boolean) {
            return value;
        }
        if (value.getClass().isEnum()) {
            return ((Enum<?>) value).name();
        }
        if (value instanceof java.time.temporal.Temporal) {
            return String.valueOf(value);
        }
        if (value instanceof Collection) {
            final List<Object> items = new ArrayList<>();
            for (final Object item : (Collection<?>) value) {
                items.add(renderShallow(item));
            }
            return items;
        }
        final Object id = nestedId(value);
        if (id != null) {
            // QWENFIXES #12: the NAME also off the DELEGATE — the wrapper's simple
            // name = the mangled spelling (ProjectEntry_afd4a740SimpleWrapper#common);
            // the readable form = EntitySimpleName#id.
            final Object entity = XdStorageObjectUtils.getWrappedObjectOrSameObject(value);
            return entity.getClass().getSimpleName() + "#" + id;
        }
        return String.valueOf(value);
    }

    private static Object nestedId(final Object reference) {
        // THE WRAPPER-AWARE RESOLUTION (2026-12-20, the UX-probe finding + the QWENFIXES
        // #12 refinement): the loaded record IS the generated wrapper — reading the id
        // THROUGH the entity-class Field against the WRAPPER instance returns the
        // wrapper's OWN (uninitialized) field slot = null → the «ProjectEntry@30bce90b»
        // noise. THE DELEGATE CARRIES THE DATA: unwrap first
        // (getWrappedObjectOrSameObject), then the entity class, then the field.
        final Object entity = XdStorageObjectUtils.getWrappedObjectOrSameObject(reference);
        final Class<?> entityClass = XdStorageObjectUtils.getEntityClass(entity.getClass());
        for (final Field f : entityClass.getDeclaredFields()) {
            for (final java.lang.annotation.Annotation a : f.getAnnotations()) {
                if (a.annotationType().getSimpleName().equals("XdStorageObjectId")) {
                    f.setAccessible(true);
                    try {
                        return f.get(entity);
                    } catch (final IllegalAccessException inaccessible) {
                        return null;
                    }
                }
            }
        }
        return null;
    }

    /** The id-shaped value: a Long when it parses, else the raw string. */
    private static Object coerceIdLike(final String raw) {
        try {
            return Long.valueOf(raw);
        } catch (final NumberFormatException notANumber) {
            return raw;
        }
    }
}
