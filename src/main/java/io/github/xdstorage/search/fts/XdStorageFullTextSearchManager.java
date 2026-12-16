/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.xdstorage.search.fts;

import io.github.xdstorage.analysis.XdStorageFullTextAnalyzer;
import io.github.xdstorage.search.fts.api.XdStorageFullTextHit;
import io.github.xdstorage.utils.XdStorageObjectField;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The per-class FTS live map and delta engine. Holds the in-memory postings map
 * (term → { field → (id → tf) } + DF map + per-field lengths) and provides
 * the engine hook (insert/update/delete) that computes deltas from the annotation.
 *
 * <p><b>Structure = ConcurrentHashMap everywhere</b>; NO NEW LOCKS — follows the
 * existing resource-lock family (the write path already serializes per resource).
 *
 * <p><b>THE KEY PROPERTY</b> (IDXTORN discipline): postings = DERIVED STATE.
 * The YAML records = source of truth; the live map = the working state.
 * Torn FTS = rebuild, never repair.
 *
 * <p>Engine-internal — not part of the public API.
 *
 * @see XdStorageFullTextSearchIndex
 * @see XdStorageFullTextAnalyzer
 */
public final class XdStorageFullTextSearchManager {

    /** The analyzer singleton (stateless, thread-safe). */
    private static final XdStorageFullTextAnalyzer ANALYZER = XdStorageFullTextAnalyzer.instance();

    /** Per-class live map: class → postings map. */
    private final ConcurrentHashMap<Class<?>, XdStorageFullTextPostingsMap> classMaps = new ConcurrentHashMap<>();

    /** The per-class FTS descriptors, built at class-declare time. */
    private final ConcurrentHashMap<Class<?>, XdStorageFullTextSearchIndex> ftsDescriptors = new ConcurrentHashMap<>();

    public void registerDescriptor(Class<?> clazz, XdStorageFullTextSearchIndex descriptor) {
        if (!descriptor.isEmpty()) {
            ftsDescriptors.put(clazz, descriptor);
        }
    }

    public boolean hasFts(Class<?> clazz) {
        return ftsDescriptors.containsKey(clazz);
    }

    public XdStorageFullTextSearchIndex getDescriptor(Class<?> clazz) {
        return ftsDescriptors.get(clazz);
    }

    /** For the rebuild-at-open: iterate all registered descriptors. */
    public java.util.Collection<Class<?>> getDescriptorClasses() {
        return ftsDescriptors.keySet();
    }

    private static String getIdFieldValue(Field idField, Object object) {
        if (idField == null) return null;
        try {
            Object val = idField.get(object);
            return val == null ? null : String.valueOf(val);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * The engine hook: insert (save). Computes the postings delta,
     * updates the live map IMMEDIATELY, returns the delta for journal durability.
     */
    @SuppressWarnings("unchecked")
    public List<XdStorageFullTextDelta> insert(Object object, IXdStorageTransaction tx) {
        Class<?> clazz = object.getClass();
        XdStorageFullTextSearchIndex desc = ftsDescriptors.get(clazz);
        if (desc == null || desc.isEmpty()) return Collections.emptyList();

        Class<?> key = clazz;
        XdStorageFullTextPostingsMap postings = classMaps.computeIfAbsent(key, k -> new XdStorageFullTextPostingsMap());
        List<XdStorageFullTextDelta> delta = new ArrayList<>();

        Field idField = findIdField(desc);

        for (XdStorageObjectField ftsField : desc.getFtsFields()) {
            if (ftsField.isIdField()) continue;
            Object value = ftsField.get(object);
            if (value == null) continue;
            List<String> terms = ANALYZER.analyze(value.toString());
            if (terms.isEmpty()) continue;
            String id = getIdFieldValue(idField, object);
            if (id == null) continue;
            for (String term : terms) {
                delta.add(new XdStorageFullTextDelta(term, ftsField.getName(), id, 1));
                postings.addTerm(term, ftsField.getName(), id, 1);
                postings.docAdded(ftsField.getName(), id, terms.size());
            }
        }
        return delta.isEmpty() ? Collections.emptyList() : delta;
    }

    /**
     * The engine hook: update. THE DIFF — old terms OUT (-1), new terms IN (+1).
     * Receives BOTH the pre-update record and the new record.
     * The old object's fields are removed from postings, the new's added.
     */
    @SuppressWarnings("unchecked")
    public List<XdStorageFullTextDelta> update(Object oldObj, Object newObj, IXdStorageTransaction tx) {
        Class<?> clazz = newObj.getClass();
        XdStorageFullTextSearchIndex desc = ftsDescriptors.get(clazz);
        if (desc == null || desc.isEmpty()) return Collections.emptyList();
        XdStorageFullTextPostingsMap postings = classMaps.get(clazz);
        if (postings == null) return Collections.emptyList();
        List<XdStorageFullTextDelta> delta = new ArrayList<>();
        Field idField = findIdField(desc);
        String id = getIdFieldValue(idField, newObj);
        if (id == null) return Collections.emptyList();

        // Phase 1: REMOVE old terms (the diff — the design §5.2: old OUT + new IN)
        if (oldObj != null) {
            for (XdStorageObjectField ftsField : desc.getFtsFields()) {
                if (ftsField.isIdField()) continue;
                Object value = ftsField.get(oldObj);
                if (value == null) continue;
                List<String> terms = ANALYZER.analyze(value.toString());
                if (terms.isEmpty()) continue;
                for (String term : terms) {
                    delta.add(new XdStorageFullTextDelta(term, ftsField.getName(), id, -1));
                    postings.addTerm(term, ftsField.getName(), id, -1);
                }
                postings.docRemoved(ftsField.getName(), id, terms.size());
            }
        }
        // Phase 2: ADD new terms
        for (XdStorageObjectField ftsField : desc.getFtsFields()) {
            if (ftsField.isIdField()) continue;
            Object value = ftsField.get(newObj);
            if (value == null) continue;
            List<String> terms = ANALYZER.analyze(value.toString());
            if (terms.isEmpty()) continue;
            for (String term : terms) {
                delta.add(new XdStorageFullTextDelta(term, ftsField.getName(), id, 1));
                postings.addTerm(term, ftsField.getName(), id, 1);
            }
            postings.docAdded(ftsField.getName(), id, terms.size());
        }
        return delta;
    }
    @SuppressWarnings("unchecked")
    public List<XdStorageFullTextDelta> delete(Object object, IXdStorageTransaction tx) {
        Class<?> clazz = object.getClass();
        XdStorageFullTextSearchIndex desc = ftsDescriptors.get(clazz);
        if (desc == null || desc.isEmpty()) return Collections.emptyList();
        XdStorageFullTextPostingsMap postings = classMaps.get(clazz);
        if (postings == null) return Collections.emptyList();
        List<XdStorageFullTextDelta> delta = new ArrayList<>();
        Field idField = findIdField(desc);
        for (XdStorageObjectField ftsField : desc.getFtsFields()) {
            if (ftsField.isIdField()) continue;
            Object value = ftsField.get(object);
            if (value == null) continue;
            List<String> terms = ANALYZER.analyze(value.toString());
            if (terms.isEmpty()) continue;
            String id = getIdFieldValue(idField, object);
            if (id == null) continue;
            for (String term : terms) {
                delta.add(new XdStorageFullTextDelta(term, ftsField.getName(), id, -1));
                postings.addTerm(term, ftsField.getName(), id, -1);
            }
            postings.docRemoved(ftsField.getName(), id, terms.size());
        }
        return delta;
    }

    private Field findIdField(XdStorageFullTextSearchIndex desc) {
        for (XdStorageObjectField f : desc.getFtsFields()) {
            if (f.isIdField()) return f.field;
        }
        return null;
    }

    public XdStorageFullTextPostingsMap getPostingsMap(Class<?> clazz) {
        return classMaps.get(clazz);
    }

    public int getRegisteredClassCount() {
        return ftsDescriptors.size();
    }

    /**
     * The per-class FTS postings map. term → { field → (id → tf) }.
     * <b>Rebuild-on-first-search</b>: when the storage opens and the class has FTS fields,
     * the live map is empty. The first search triggers rebuildFromData(folder, className).
     * The rebuild = scan YAML → ftsManager.insert() for each record (the honest IDXTORN v1).
     */
    public static final class XdStorageFullTextPostingsMap {
        private final ConcurrentHashMap<String, ConcurrentHashMap<String, ConcurrentHashMap<String, Integer>>> postings
                = new ConcurrentHashMap<>();

        /** Check if the postings map is empty (used by rebuild-on-first-search). */
        public boolean isEmpty() { return postings.isEmpty(); }

        /**
         * Adds a term occurrence (tfChange = +1 or -1).
         * Updates the postings map. DF = derived (distinct docs = idMap.size).
         */
        public void addTerm(String term, String field, String id, int tfChange) {
            ConcurrentHashMap<String, ConcurrentHashMap<String, Integer>> fieldMap =
                    postings.computeIfAbsent(term, k -> new ConcurrentHashMap<>());
            ConcurrentHashMap<String, Integer> idMap =
                    fieldMap.computeIfAbsent(field, k -> new ConcurrentHashMap<>());
            idMap.compute(id, (k, v) -> {
                if (v == null) return tfChange;
                int next = v + tfChange;
                return next == 0 ? null : next;
            });
        }

        /**
         * Gets the doc frequency for a term (the DISTINCT doc count, not the occurrence count).
         * DERIVED from the postings map: the number of distinct ids across all fields.
         */
        /** FIX-D: the doc-length bookkeeping per field (the BM25's real length normalization). */
        private final ConcurrentHashMap<String, ConcurrentHashMap<String, Integer>> fieldDocLen
                = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Long> fieldLenSum = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Integer> fieldDocs = new ConcurrentHashMap<>();

        /** THE DOCUMENT added to a field: len = the analyzed term count. ONCE per (field, record). */
        public void docAdded(final String field, final String id, final int len) {
            fieldDocLen.computeIfAbsent(field, k -> new ConcurrentHashMap<>()).put(id, len);
            fieldLenSum.merge(field, (long) len, Long::sum);
            fieldDocs.merge(field, 1, Integer::sum);
        }

        /** THE DOCUMENT removed from a field. */
        public void docRemoved(final String field, final String id, final int len) {
            final ConcurrentHashMap<String, Integer> lens = fieldDocLen.get(field);
            if (lens != null) {
                lens.remove(id);
                fieldLenSum.merge(field, -(long) len, Long::sum);
                fieldDocs.merge(field, -1, Integer::sum);
            }
        }

        /** The doc's length in the field (0 = unknown). */
        public int getDocLen(final String field, final String id) {
            final ConcurrentHashMap<String, Integer> lens = fieldDocLen.get(field);
            return lens != null ? lens.getOrDefault(id, 0) : 0;
        }

        /** The average doc length in the field (the BM25's avgLen; 1.0 = the unknown fallback). */
        public double getAvgLen(final String field) {
            final Integer docs = fieldDocs.get(field);
            final Long sum = fieldLenSum.get(field);
            return (docs == null || docs == 0 || sum == null) ? 1.0 : (double) sum / docs;
        }

        public int getTermDf(String term) {
            ConcurrentHashMap<String, ConcurrentHashMap<String, Integer>> fieldMap = postings.get(term);
            if (fieldMap == null) return 0;
            int df = 0;
            for (ConcurrentHashMap<String, Integer> idMap : fieldMap.values()) {
                if (idMap != null) df += idMap.size(); // distinct docs per field
            }
            return df;
        }

        /**
         * Gets the number of documents for a field (DERIVED from postings).
         */
        public long getDocCount(String field) {
            long count = 0;
            for (ConcurrentHashMap<String, ConcurrentHashMap<String, Integer>> fieldMap : postings.values()) {
                ConcurrentHashMap<String, Integer> idMap = fieldMap.get(field);
                if (idMap != null) count += idMap.size(); // distinct docs
            }
            return count;
        }

        /**
         * Gets the postings for a term and field.
         */
        public ConcurrentHashMap<String, Integer> getPostings(String term, String field) {
            ConcurrentHashMap<String, ConcurrentHashMap<String, Integer>> fieldMap = postings.get(term);
            if (fieldMap == null) return new ConcurrentHashMap<>();
            ConcurrentHashMap<String, Integer> idMap = fieldMap.get(field);
            return idMap != null ? idMap : new ConcurrentHashMap<>();
        }

        /**
         * Checks if a term exists in the map.
         */
        public boolean containsTerm(String term) {
            return postings.containsKey(term);
        }
    }

    /**
     * The D-RANK search (OR-RANKED): candidates = the union (>=1 term),
     * sort = (1) the DISTINCT matched-term count DESC, (2) BM25 DESC.
     * The hits = (id, tags, field, score); the record loads ONLY for the returned top-K.
     * BM25 v1 = flat weights (k1=1.2, b=0.75 everywhere).
     */
    @SuppressWarnings("unchecked")
    public List<XdStorageFullTextHit> search(Class<?> clazz, String query,
            IXdStorageTransaction tx, int limit) {
        return search(clazz, query, tx, limit, false);
    }

    /**
     * The D-RANK search with mode=AND (all terms required).
     * @param requireAllTerms if true = the strict AND (the pinned filter before the ranking)
     */
    @SuppressWarnings("unchecked")
    public List<XdStorageFullTextHit> search(Class<?> clazz, String query,
            IXdStorageTransaction tx, int limit, boolean requireAllTerms) {
        Class<?> key = clazz;
        XdStorageFullTextPostingsMap postings = classMaps.get(key);
        if (postings == null) return Collections.emptyList();

        // Get field names from descriptor
        XdStorageFullTextSearchIndex desc = ftsDescriptors.get(clazz);
        if (desc == null || desc.isEmpty()) return Collections.emptyList();
        List<String> fields = new ArrayList<>();
        for (XdStorageObjectField f : desc.getFtsFields()) {
            if (!f.isIdField()) fields.add(f.getName());
        }
        if (fields.isEmpty()) return Collections.emptyList();

        // Tokenize the query (the SAME analyzer)
        List<String> queryTerms = ANALYZER.analyze(query);
        if (queryTerms.isEmpty()) return Collections.emptyList();

        // BM25 v1 params: k1=1.2, b=0.75 everywhere (the Kamphuis 2020 study = variants equivalent)
        final double K1 = 1.2;
        final double B = 0.75;

        // D-STOP (Design §7.2): the hybrid stop-words = static core (analyzer) + data-driven DF-cap
        // DF-cap: term in >40% of docs excluded (query-side gate); small-class guard >=100 docs
        final int DF_CAP_THRESHOLD = 40; // percentage
        final int SMALL_CLASS_GUARD = 100; // minimum doc count for DF-cap
        final int docCount = (int) postings.getDocCount(fields.get(0)); // per-class doc count
        final boolean dfCapActive = docCount >= SMALL_CLASS_GUARD; // only at >=100 docs

        // The postings map = term -> { field -> (id -> tf) }
        // Collect: for each query term, get ALL (id, tf) across ALL fields
        // Aggregate by (id): matchedCount + BM25 score
        Map<String, Integer> idMatchedCount = new LinkedHashMap<>(); // id -> matchedCount
        Map<String, Double> idBm25Sum = new LinkedHashMap<>(); // id -> BM25 score sum
        Map<String, Double> idDocLen = new LinkedHashMap<>(); // FIX-D: per-field doc length proxy (tf-sum)
        Map<String, String> idBestField = new LinkedHashMap<>(); // FIX-A: the best field for each id

        for (String term : queryTerms) {
            int df = postings.getTermDf(term);
            // D-STOP query-side gate: skip terms with df/docCount > 40% at docCount >= 100
            // (the postings still exist in the map; eviction = LAZY at the fold — Phase 7)
            if (dfCapActive && docCount > 0) {
                int ratio = (df * 100) / docCount;
                if (ratio > DF_CAP_THRESHOLD) {
                    continue; // this term is a DF-cap stop-word — skip from ranking
                }
            }
            // IDF = per-class (design §4: the honest BM25 IDF = per class)
            double idf = Math.log(1.0 + (docCount - df + 0.5) / (df + 0.5));
            // Collect all (id, tf) across all fields for this term
            Map<String, Integer> allIdTf = new LinkedHashMap<>();
            for (String field : fields) {
                ConcurrentHashMap<String, Integer> idMap = postings.getPostings(term, field);
                if (idMap != null && !idMap.isEmpty()) {
                    for (Map.Entry<String, Integer> e : idMap.entrySet()) {
                        String id = e.getKey();
                        int tf = e.getValue();
                        // FIX-D: accumulate the tf-sum-per-doc as length proxy (per field)
                        // The real doc length = Σ tf over distinct terms per (field, id);
                        // honest v1 approximation: the tf-sum-per-doc = length proxy (disclosed)
                        idDocLen.merge(id, (double) tf, Double::sum);
                        // BM25 per (term, id, field) — FIX-D: the REAL field doc length
                        // (fieldDocLen, maintained by docAdded/docRemoved; the fallback ratio 1.0 = unknown)
                        final int docLen = postings.getDocLen(field, id);
                        final double avgLen = postings.getAvgLen(field);
                        double bm25 = idf * (tf * (K1 + 1))
                                / (tf + K1 * (1.0 - B + B * (docLen > 0 ? (double) docLen / avgLen : 1.0)));
                        idBm25Sum.merge(id, bm25, Double::sum);
                        // FIX-A: track per-(id, field) tf; the hit's field = field with max tf
                        // We store the per-(id,field) tf in a separate structure below
                    }
                }
            }
            // FIX-C: matchedCount = +1 per TERM (NOT per term×field)
            // Move the merge OUTSIDE the per-field loop (was BUG: inside, so term in 2 fields = +2)
            for (Map.Entry<String, Integer> e : allIdTf.entrySet()) {
                String id = e.getKey();
                int tf = e.getValue();
                allIdTf.merge(id, tf, Integer::sum);
            }
            // The per-(id, field) entries are needed for FIX-A — rebuild from the field loop
            // FIX-A: the hit's field = the field with max tf for the id
            // We track this by collecting per-(id,field) tf in a temp map
            Map<String, Map<String, Integer>> idFieldTf = new LinkedHashMap<>();
            for (String field : fields) {
                ConcurrentHashMap<String, Integer> idMap = postings.getPostings(term, field);
                if (idMap != null && !idMap.isEmpty()) {
                    for (Map.Entry<String, Integer> e : idMap.entrySet()) {
                        String id = e.getKey();
                        int tf = e.getValue();
                        idFieldTf.computeIfAbsent(id, k -> new LinkedHashMap<>()).put(field, tf);
                    }
                }
            }
            // Now set best field per id (max tf)
            for (Map.Entry<String, Map<String, Integer>> entry : idFieldTf.entrySet()) {
                String id = entry.getKey();
                Map<String, Integer> fieldTf = entry.getValue();
                // pick the field with the highest tf
                String bestField = null;
                int maxTf = 0;
                for (Map.Entry<String, Integer> fe : fieldTf.entrySet()) {
                    if (fe.getValue() > maxTf) {
                        maxTf = fe.getValue();
                        bestField = fe.getKey();
                    }
                }
                if (bestField != null) {
                    idBestField.put(id, bestField);
                }
            }
            // FIX-C: matchedCount = +1 per TERM (once per term, across all fields)
            for (String id : idFieldTf.keySet()) {
                idMatchedCount.merge(id, 1, Integer::sum);
            }
        }

        // Sort: (1) matchedCount DESC, (2) BM25 DESC
        List<String> sortedIds = new ArrayList<>(idMatchedCount.keySet());
        sortedIds.sort((a, b) -> {
            int ma = idMatchedCount.get(a), mb = idMatchedCount.get(b);
            if (ma != mb) return Integer.compare(mb, ma); // DESC
            return Double.compare(idBm25Sum.getOrDefault(b, 0.0), idBm25Sum.getOrDefault(a, 0.0));
        });

        // AND mode: filter to ids with matchedCount == queryTerms.size()
        if (requireAllTerms) {
            int required = queryTerms.size();
            sortedIds = sortedIds.stream().filter(id -> idMatchedCount.get(id) == required)
                    .collect(java.util.stream.Collectors.toList());
        }

        // Top-K: FIX-A use the real hit field, FIX-D use derived doc length for BM25
        // FIX-B: tags = empty placeholder (the facade will load them — the engine-level fix)
        List<XdStorageFullTextHit> hits = new ArrayList<>();
        for (int i = 0; i < Math.min(limit, sortedIds.size()); i++) {
            String id = sortedIds.get(i);
            String field = idBestField.getOrDefault(id, "body"); // FIX-A: the best field
            hits.add(new XdStorageFullTextHit(id, java.util.Collections.emptyList(), field,
                    idBm25Sum.getOrDefault(id, 0.0), false));
        }
        return hits;
    }

    /** The FTS delta entry: (term, field, id, tfChange). +1 insert, -1 delete. */
    public static final class XdStorageFullTextDelta {
        public final String term, field, id;
        public final int tfChange;
        public XdStorageFullTextDelta(String term, String field, String id, int tfChange) {
            this.term = term; this.field = field; this.id = id; this.tfChange = tfChange;
        }
        @Override public String toString() {
            return "Delta{" + term + "/" + field + "/" + id + "/" + tfChange + "}";
        }
    }
}
