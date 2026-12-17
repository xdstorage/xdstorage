package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.fts.index.XdStorageFullTextAnalyzer;
import io.github.xdstorage.fts.index.XdStorageStringTermsCatalogue;
import io.github.xdstorage.fts.index.XdStorageStringTermsLeaf;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.utils.XdStorageClassInfo;
import io.github.xdstorage.utils.XdStorageObjectIdField;
import io.github.xdstorage.utils.XdStorageObjectField;
import io.github.xdstorage.utils.XdStorageObjectUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

/** 47 FTS v2 «КОРЕНЬ → ОДНОКОРЕННЫЕ СЛОВА» (the maintainer's directive,
 *  2026-12-17). The index = THE FLAT ROOT CATALOGUE: the stem → the leaf (the
 *  same-root word forms + the document postings). ONE node update per term (the
 *  v1 char-trie = 11-15 ball updates per term × the cascade = the measured
 *  ~110 s/record verdict). The API = unchanged; the v1 char-trie resources in
 *  the existing bases = ignored by the field-shape seam and rebuilt from the
 *  writes. */
public class XdStorageFullTextSearchManager {

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(XdStorageFullTextSearchManager.class);

    private final ReentrantLock lock = new ReentrantLock();

    private final IXdFileStorage storage;

    private final AtomicReference<XdStorageStringTermsCatalogue> catalogueReference =
            new AtomicReference<>();

    public XdStorageFullTextSearchManager(IXdFileStorage storage) {
        this.storage = storage;
    }

    /** The class-scoped search — the OR-RANKED default (the builder = the
     *  matched-roots dedupe per object) or the strict AND (the hits with ALL the
     *  query roots matched). */
    public List<XdStorageStringTermsHit> find(final Class<?> cl, final String searchText,
            final int limit, final boolean requireAllTerms, final IXdStorageTransaction transaction)
            throws XdStorageException {
        final List<XdStorageStringTermsHit> hits = search(searchText, limit);
        final List<XdStorageStringTermsHit> out = new ArrayList<>();
        final List<String> queryWords =
                XdStorageFullTextAnalyzer.getInstance().analyze(searchText);
        for (final XdStorageStringTermsHit hit : hits) {
            if (cl != null && !cl.isInstance(hit.getObject())) {
                continue;   // the class filter
            }
            if (requireAllTerms && !hit.getWords().containsAll(queryWords)) {
                continue;   // the strict AND: all the query roots must match
            }
            out.add(hit);
            if (out.size() >= limit) {
                break;
            }
        }
        return out;
    }

    /** The flat root lookup per query stem. The MVCC-consistent document loads;
     *  the deleted documents drop out naturally. */
    public List<XdStorageStringTermsHit> search(String searchText, int limit)
            throws XdStorageException {
        final XdStorageFullTextAnalyzer analyzer = XdStorageFullTextAnalyzer.getInstance();
        final XdStorageStringTermsCatalogue catalogue = peekCatalogue();

        final XdStorageStringTermsHit.Builder hitsBuilder = XdStorageStringTermsHit.builder();
        if (catalogue != null) {
            for (final String stem : analyzer.analyze(searchText)) {
                final XdStorageStringTermsLeaf leaf = catalogue.getRoot(stem);
                if (leaf == null) {
                    continue;
                }
                for (final Map.Entry<String, String> entry : leaf.getDocuments().entrySet()) {
                    final Object document = resolveDocument(storage, entry.getKey(), entry.getValue());
                    if (document != null) {
                        hitsBuilder.addObject(entry.getKey(), stem, document);
                    }
                }
            }
        }
        return hitsBuilder.build();
    }

    public void insert(Object object) throws XdStorageException {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(object.getClass());
        if (clInfo.getFtsFields().isEmpty()) {
            // the no-FTS classes must not create/persist the Catalogue — the guard
            // keeps the plain saves Catalogue-free
            return;
        }
        final Object objectId = clInfo.getIdField().get(object);
        final String entityFqcn = XdStorageObjectUtils.getEntityClass(object.getClass()).getName();

        final XdStorageStringTermsCatalogue catalogue = getOrCreateTermsCatalogue();
        final XdStorageFullTextAnalyzer analyzer = XdStorageFullTextAnalyzer.getInstance();

        boolean mutated = false;
        for (final XdStorageObjectField field : clInfo.getFtsFields().values()) {
            // the String field or the String collection (the tags) — per-element
            for (final String text : textsOf(field.get(object))) {
                // v2.1: the in-memory batch mutation; ONE catalogue persist per record
                for (final Map.Entry<String, java.util.Set<String>> root
                        : analyzer.analyzeByRoot(text).entrySet()) {
                    final XdStorageStringTermsLeaf leaf = catalogue.getOrCreateRoot(root.getKey());
                    leaf.addDocument(objectId, entityFqcn, root.getValue());
                    mutated = true;
                }
            }
        }
        if (mutated) {
            storage.update(catalogue);   // the single document write (the leaves inside)
        }
    }

    /** THE ATOMIC RE-INDEX (v2.1.1, the live-run fix 2026-12-17): the old
     *  delete()+insert() pair staged THE SAME catalogue resource TWICE in one
     *  tx — the committed state kept the retraction but lost the re-embed
     *  (the rebuild-walk replica: 3 docs → 0). Now: one in-memory pass (the
     *  old roots out, the new roots in, the forms updated), ONE persist. */
    public void update(Object oldObject, Object newObject) throws XdStorageException {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(newObject.getClass());
        if (clInfo.getFtsFields().isEmpty()) {
            return;
        }
        final Object objectId = clInfo.getIdField().get(newObject);
        // THE ENTITY CLASS (the wrapper-fix): the before-image load carries the
        // generated wrapper class — the postings must name the ENTITY
        final String entityFqcn = XdStorageObjectUtils.getEntityClass(newObject.getClass()).getName();
        final XdStorageFullTextAnalyzer analyzer = XdStorageFullTextAnalyzer.getInstance();
        final XdStorageStringTermsCatalogue catalogue = peekCatalogue();
        if (catalogue == null) {
            return;
        }
        boolean mutated = false;
        // the old roots out (the walk-only retraction)
        if (oldObject != null) {
            for (final XdStorageObjectField field : clInfo.getFtsFields().values()) {
                for (final String text : textsOf(field.get(oldObject))) {
                    for (final String stem : analyzer.analyze(text)) {
                        final XdStorageStringTermsLeaf leaf = catalogue.getRoot(stem);
                        if (leaf != null && leaf.removeDocument(objectId)) {
                            mutated = true;
                        }
                    }
                }
            }
        }
        // the new roots in
        for (final XdStorageObjectField field : clInfo.getFtsFields().values()) {
            for (final String text : textsOf(field.get(newObject))) {
                for (final Map.Entry<String, java.util.Set<String>> root
                        : analyzer.analyzeByRoot(text).entrySet()) {
                    final XdStorageStringTermsLeaf leaf = catalogue.getOrCreateRoot(root.getKey());
                    leaf.addDocument(objectId, entityFqcn, root.getValue());
                    mutated = true;
                }
            }
        }
        if (mutated) {
            storage.update(catalogue);   // the single persist
        }
    }

    public void delete(Object object) throws XdStorageException {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(object.getClass());
        if (clInfo.getFtsFields().isEmpty()) {
            return;   // the no-FTS classes: nothing to remove
        }
        final Object objectId = clInfo.getIdField().get(object);

        final XdStorageStringTermsCatalogue catalogue = peekCatalogue();
        if (catalogue == null) {
            return;   // nothing indexed — nothing to retract
        }

        final XdStorageFullTextAnalyzer analyzer = XdStorageFullTextAnalyzer.getInstance();
        boolean mutated = false;
        for (final XdStorageObjectField field : clInfo.getFtsFields().values()) {
            for (final String text : textsOf(field.get(object))) {
                // the walk-only removal by the roots: nothing is created here
                for (final String stem : analyzer.analyze(text)) {
                    final XdStorageStringTermsLeaf leaf = catalogue.getRoot(stem);
                    if (leaf != null && leaf.removeDocument(objectId)) {
                        mutated = true;
                    }
                }
            }
        }
        if (mutated) {
            storage.update(catalogue);   // the single document write
        }
    }

    /** The field value → the non-empty texts (the String itself / the String
     *  collection elements). */
    private List<String> textsOf(final Object value) {
        final List<String> texts = new ArrayList<>();
        if (value instanceof Collection) {
            for (final Object element : (Collection<?>) value) {
                if (element != null && !String.valueOf(element).trim().isEmpty()) {
                    texts.add(String.valueOf(element));
                }
            }
        } else if (value != null && !String.valueOf(value).trim().isEmpty()) {
            texts.add(String.valueOf(value));
        }
        return texts;
    }

    /** The posting resolution — the class FQCN from the posting, the load by the
     *  id in the current (thread-bound) transaction; the absent/deleted = null. */
    private Object resolveDocument(final IXdFileStorage storage, final String objectId,
            final String className) throws XdStorageException {
        try {
            final Class<?> cl = Class.forName(className);
            // THE ID TYPE RESTORE (the live run 2026-12-17): the postings = the STRING
            // ids (the plain map contract), but the documents carry the TYPED ids —
            // the Long-id record = load(class, "1") = the type mismatch = the
            // not-found = the hit silently dropped. The id type = the class metadata.
            final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
            final XdStorageObjectIdField idField = clInfo.getIdField();
            final Object typedId;
            final Class<?> idType = idField != null && idField.field != null
                    ? idField.field.getType() : String.class;
            if (idType == Long.class || idType == long.class) {
                typedId = Long.valueOf(objectId);
            } else if (idType == Integer.class || idType == int.class) {
                typedId = Integer.valueOf(objectId);
            } else {
                typedId = objectId;
            }
            return storage.load(cl, typedId);
        } catch (final ClassNotFoundException e) {
            throw new XdStorageException("the FTS posting names an unloadable class " + className, e);
        }
    }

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
            // REBUILD-AT-OPEN: the persisted index reloads as the whole graph
            catalogue = storage.load(XdStorageStringTermsCatalogue.class,
                    XdStorageStringTermsCatalogue.FTS_CATALOGUE_ID);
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
                fresh.setId(XdStorageStringTermsCatalogue.FTS_CATALOGUE_ID);
                if (catalogueReference.compareAndSet(null, fresh)) {
                    storage.save(fresh);
                }
            }
            return catalogueReference.get();
        } finally {
            lock.unlock();
        }
    }

    /** 47 FTS (the design §2): the class's FTS state — the fields from the class
     *  metadata, the state from the catalogue presence, the doc count = the
     *  distinct postings of the class (the read-only walk). */
    public XdStorageFullTextStatus statusOf(final Class<?> clazz) throws XdStorageException {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(clazz);
        final List<String> fields = new ArrayList<>(clInfo.getFtsFields().keySet());
        // the status serves OUTSIDE the transactions — the load + the walk run in
        // the short internal probe tx (the explain pattern), rolled back immediately;
        // the LAZY leaf fields = accessible only in-transaction (the live run caught it)
        XdStorageStringTermsCatalogue catalogue = catalogueReference.get();
        int documents = -1;
        if (catalogue != null) {
            documents = countClassDocuments(catalogue, clazz.getName());
        } else {
            final IXdStorageTransaction probeTx = storage.beginTransaction();
            try {
                catalogue = storage.load(XdStorageStringTermsCatalogue.class,
                        XdStorageStringTermsCatalogue.FTS_CATALOGUE_ID);
                if (catalogue != null) {
                    documents = countClassDocuments(catalogue, clazz.getName());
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
        return new XdStorageFullTextStatus(clazz.getName(),
                XdStorageFullTextStatus.State.BUILT, fields, documents);
    }

    private int countClassDocuments(final XdStorageStringTermsCatalogue catalogue,
            final String fqcn) {
        final java.util.Set<String> ids = new java.util.HashSet<>();
        for (final XdStorageStringTermsLeaf leaf : catalogue.getRoots().values()) {
            for (final Map.Entry<String, String> posting : leaf.getDocuments().entrySet()) {
                if (fqcn.equals(posting.getValue())) {
                    ids.add(posting.getKey());
                }
            }
        }
        return ids.size();
    }
}
