package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.fts.index.XdStorageFullTextAnalyzer;
import io.github.xdstorage.fts.index.XdStorageStringTermsBall;
import io.github.xdstorage.fts.index.XdStorageStringTermsCatalogue;
import io.github.xdstorage.fts.index.XdStorageStringTermsLeaf;
import io.github.xdstorage.utils.XdStorageClassInfo;
import io.github.xdstorage.utils.XdStorageObjectField;
import io.github.xdstorage.utils.XdStorageObjectUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

public class XdStorageFullTextSearchManager {

    private final ReentrantLock lock = new ReentrantLock();

    private final IXdFileStorage storage;

    private final AtomicReference<XdStorageStringTermsCatalogue> catalogueReference = new AtomicReference<>();

    public XdStorageFullTextSearchManager(IXdFileStorage storage) {
        this.storage = storage;
    }

    /**
     * 47 FTS: the class-scoped search — the trie walk per the query terms, the
     * results filtered to the class's instances, the OR-RANKED default (the
     * builder = the matched-words dedupe per object) or the strict AND (the hits
     * with ALL the query words matched).
     *
     * @param cl               the entity class filter (null = all the classes)
     * @param searchText       the raw search text (the analyzer processes it)
     * @param limit            the max hits
     * @param requireAllTerms  true = the strict AND (all the query terms must match)
     * @param transaction      the current transaction (the FTS = the live in-memory
     *                         index — the MVCC snapshot semantics do not apply; the
     *                         parameter = the interface contract)
     */
    public List<XdStorageStringTermsHit> find(final Class<?> cl, final String searchText,
            final int limit, final boolean requireAllTerms, final IXdStorageTransaction transaction)
            throws XdStorageException {
        final List<XdStorageStringTermsHit> hits = search(searchText, limit);
        final List<XdStorageStringTermsHit> out = new ArrayList<>();
        final XdStorageFullTextAnalyzer analyzer = XdStorageFullTextAnalyzer.getInstance();
        final List<String> queryWords = analyzer.analyze(searchText);
        for (final XdStorageStringTermsHit hit : hits) {
            if (cl != null && !cl.isInstance(hit.getObject())) {
                continue;   // the class filter
            }
            if (requireAllTerms && !hit.getWords().containsAll(queryWords)) {
                continue;   // the strict AND: all the query terms must match
            }
            out.add(hit);
            if (out.size() >= limit) {
                break;
            }
        }
        return out;
    }

    public List<XdStorageStringTermsHit> search(String searchText, int limit) throws XdStorageException {
        XdStorageFullTextAnalyzer analyzer = XdStorageFullTextAnalyzer.getInstance();
        XdStorageStringTermsCatalogue catalogue = getOrCreateTermsCatalogue();

        XdStorageStringTermsHit.Builder hitsBuilder = XdStorageStringTermsHit.builder();
        if (catalogue != null) {
            List<String> words = analyzer.analyze(searchText);

            // 47 FTS: the walk mirrors the insert's chain exactly — root[c0] → the
            // children c1..c(n-2) → the leaf AT ball[c(n-2)] (the leaf id = the full
            // term). The previous walk re-resolved the catalogue root on every null
            // descent (the silent restart per char) and landed on the WRONG leaves
            // (the round-trip revealer: "журна" returned an unrelated note).
            for (String word : words) {
                XdStorageStringTermsBall termsBall = catalogue.getCatalogue().get(word.charAt(0));
                if (termsBall == null) {
                    continue;
                }
                for (int i = 1; i < word.length() - 1; ++i) {
                    termsBall = termsBall.getChildren().get(word.charAt(i));
                    if (termsBall == null) {
                        break;
                    }
                }
                if (termsBall == null) {
                    continue;
                }
                XdStorageStringTermsLeaf leaf = termsBall.getLeaf();
                if (leaf != null) {
                    for (Map.Entry<String, String> entry : leaf.getDocuments().entrySet()) {
                        // the postings = id → the class FQCN; the document resolves by
                        // the MVCC-consistent load (the deleted docs drop out naturally)
                        final Object document = resolveDocument(storage, entry.getKey(), entry.getValue());
                        if (document != null) {
                            hitsBuilder.addObject(entry.getKey(), word, document);
                        }
                    }
                }
            }
        }
        return hitsBuilder.build();
    }

    // TODO(47-FTS, next increment): update/delete = the WORKING methods (the
    //  walk-only delete, no node creation) but NOT wired into XdStorage — the
    //  facade hooks land with the old-copy handling for update (the engine's
    //  update has no the-before-image at hand) and the leaf pruning at zero
    //  postings (the empty leaves = harmless but the trie grows).

    public void insert(Object object) throws XdStorageException {
        XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(object.getClass());
        if (clInfo.getFtsFields().isEmpty()) {
            // 47 FTS: the no-FTS classes must not create/persist the Catalogue —
            // the guard keeps the plain saves Catalogue-free
            return;
        }
        Object objectId = clInfo.getIdField().get(object);

        XdStorageStringTermsCatalogue catalogue = getOrCreateTermsCatalogue();

        for (XdStorageObjectField field : clInfo.getFtsFields().values()) {
            // 47 FTS: the String field or the String collection (the tags) —
            // the elements index per-element
            for (String word : analyzeFieldValue(field.get(object))) {
                XdStorageStringTermsBall termsBall = null;

                for (int i = 0; i < word.length(); ++i) {
                    Character ch = word.charAt(i);
                    if (termsBall == null) {
                        termsBall = catalogue.getOrCreateTermsBall(storage, ch);
                        continue;
                    }

                    // register document
                    if (i == word.length() - 1) {
                        XdStorageStringTermsLeaf termsLeaf = termsBall.getOrCreateTermsLeaf(storage, ch);
                        termsLeaf.addObject(storage, objectId, object);
                    } else {
                        termsBall = termsBall.getOrCreateTermsBall(storage, ch);
                    }
                }
            }
        }
    }

    public void update(Object oldObject, Object newObject) throws XdStorageException {
        delete(oldObject);
        insert(newObject);
    }

    /** 47 FTS: the field value → the terms — the String or the String collection
     *  (each element analyzed separately; the null/empty = no terms). */
    private List<String> analyzeFieldValue(final Object value) {
        if (value == null) {
            return java.util.Collections.emptyList();
        }
        if (value instanceof Collection) {
            final List<String> words = new ArrayList<>();
            for (final Object element : (Collection<?>) value) {
                if (element != null) {
                    words.addAll(XdStorageFullTextAnalyzer.getInstance().analyze(element.toString()));
                }
            }
            return words;
        }
        return XdStorageFullTextAnalyzer.getInstance().analyze(value.toString());
    }

    public void delete(Object object) throws XdStorageException {
        XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(object.getClass());
        if (clInfo.getFtsFields().isEmpty()) {
            return;   // the no-FTS classes: nothing to remove
        }
        Object objectId = clInfo.getIdField().get(object);

        XdStorageStringTermsCatalogue catalogue = getOrCreateTermsCatalogue();

        for (XdStorageObjectField field : clInfo.getFtsFields().values()) {

            // 47 FTS: the String field or the String collection
            List<String> words = analyzeFieldValue(field.get(object));
            for (String word : words) {
                // 47 FTS: the WALK-ONLY removal — the previous walk used the
                // getOrCreate variants and CREATED the trie nodes for the removed
                // words (the deletion as the pollution source)
                XdStorageStringTermsBall termsBall = catalogue.getCatalogue().get(word.charAt(0));
                if (termsBall == null) {
                    continue;
                }
                for (int i = 1; i < word.length() - 1; ++i) {
                    termsBall = termsBall.getChildren().get(word.charAt(i));
                    if (termsBall == null) {
                        break;
                    }
                }
                if (termsBall == null) {
                    continue;
                }
                XdStorageStringTermsLeaf termsLeaf = termsBall.getLeaf();
                if (termsLeaf != null) {
                    termsLeaf.removeObject(storage, objectId, object);
                }
            }
        }
    }

    /** 47 FTS: the posting resolution — the class FQCN from the posting, the load by
     *  the id in the current (thread-bound) transaction; the absent/deleted = null. */
    private Object resolveDocument(final IXdFileStorage storage, final String objectId,
            final String className) throws XdStorageException {
        try {
            final Class<?> cl = Class.forName(className);
            return storage.load(cl, objectId);
        } catch (final ClassNotFoundException e) {
            throw new XdStorageException("the FTS posting names an unloadable class " + className, e);
        }
    }

    /** 47 FTS: the deterministic root id — the load-at-open key. The previous code
     *  left the catalogue id unset = the engine assigned a UUID = unloadable by id
     *  (the reopen served the EMPTY trie — the round-trip reopen pin caught it). */
    private static final String FTS_CATALOGUE_ID = "fts-fulltext-catalogue";

    /** The read-only catalogue access: the live reference or the load-at-open —
     *  NEVER creates (the status/search probes stay side-effect-free). */
    private XdStorageStringTermsCatalogue peekCatalogue() throws XdStorageException {
        XdStorageStringTermsCatalogue catalogue = catalogueReference.get();
        if (catalogue != null) {
            return catalogue;
        }
        lock.lock();
        try {
            catalogue = catalogueReference.get();
            if (catalogue != null) {
                return catalogue;
            }
            // REBUILD-AT-OPEN (47 FTS): the persisted trie reloads as the whole graph
            // (the children balls, the leaves, the postings) — no empty restart
            catalogue = storage.load(XdStorageStringTermsCatalogue.class, FTS_CATALOGUE_ID);
            if (catalogue != null) {
                catalogueReference.set(catalogue);
            }
            return catalogue;
        } finally {
            lock.unlock();
        }
    }

    private XdStorageStringTermsCatalogue getOrCreateTermsCatalogue() throws XdStorageException {
        final XdStorageStringTermsCatalogue existing = peekCatalogue();
        if (existing != null) {
            return existing;
        }
        lock.lock();
        try {
            if (catalogueReference.get() == null) {
                final XdStorageStringTermsCatalogue fresh = new XdStorageStringTermsCatalogue();
                fresh.setId(FTS_CATALOGUE_ID);
                if (catalogueReference.compareAndSet(null, fresh)) {
                    storage.save(fresh);
                }
            }
            return catalogueReference.get();
        } finally {
            lock.unlock();
        }
    }

    /** 47 FTS (the design §2): the class's FTS state for the agents — the fields
     *  from the class metadata, the state from the catalogue presence, the doc
     *  count = the distinct postings of the class (the read-only trie walk). */
    public XdStorageFullTextStatus statusOf(final Class<?> clazz) throws XdStorageException {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(clazz);
        final List<String> fields = new ArrayList<>(clInfo.getFtsFields().keySet());
        // the status serves OUTSIDE the transactions — the catalogue load runs in the
        // short internal probe tx (the explain pattern), rolled back immediately;
        // the loaded graph warms the live reference for the following searches
        XdStorageStringTermsCatalogue catalogue = catalogueReference.get();
        if (catalogue == null) {
            final IXdStorageTransaction probeTx = storage.beginTransaction();
            try {
                catalogue = storage.load(XdStorageStringTermsCatalogue.class, FTS_CATALOGUE_ID);
                if (catalogue != null) {
                    catalogueReference.compareAndSet(null, catalogue);
                }
            } finally {
                storage.rollbackTransaction(probeTx);
            }
        }
        if (fields.isEmpty() || catalogue == null) {
            return new XdStorageFullTextStatus(clazz.getName(),
                    XdStorageFullTextStatus.State.MISSING, fields, 0);
        }
        final java.util.Set<String> ids = new java.util.HashSet<>();
        for (final XdStorageStringTermsBall ball : catalogue.getCatalogue().values()) {
            collectClassDocuments(ball, clazz.getName(), ids);
        }
        return new XdStorageFullTextStatus(clazz.getName(),
                XdStorageFullTextStatus.State.BUILT, fields, ids.size());
    }

    private void collectClassDocuments(final XdStorageStringTermsBall ball, final String fqcn,
            final java.util.Set<String> ids) {
        final XdStorageStringTermsLeaf leaf = ball.getLeaf();
        if (leaf != null) {
            for (final Map.Entry<String, String> posting : leaf.getDocuments().entrySet()) {
                if (fqcn.equals(posting.getValue())) {
                    ids.add(posting.getKey());
                }
            }
        }
        for (final XdStorageStringTermsBall child : ball.getChildren().values()) {
            collectClassDocuments(child, fqcn, ids);
        }
    }
}
