package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.fts.index.XdStorageFullTextAnalyzer;
import io.github.xdstorage.fts.index.XdStorageStringTermsBall;
import io.github.xdstorage.fts.index.XdStorageStringTermsCatalogue;
import io.github.xdstorage.fts.index.XdStorageStringTermsLeaf;
import io.github.xdstorage.utils.XdStorageClassInfo;
import io.github.xdstorage.utils.XdStorageObjectField;
import io.github.xdstorage.utils.XdStorageObjectUtils;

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

    public List<XdStorageStringTermsHit> search(String searchText, int limit) throws XdStorageException {
        XdStorageFullTextAnalyzer analyzer = XdStorageFullTextAnalyzer.getInstance();
        XdStorageStringTermsCatalogue catalogue = getOrCreateTermsCatalogue();

        XdStorageStringTermsHit.Builder hitsBuilder = XdStorageStringTermsHit.builder();
        if (catalogue != null) {
            List<String> words = analyzer.analyze(searchText);
            XdStorageStringTermsBall termsBall = null;

            for (String word : words) {
                for (int i = 0; i < word.length(); ++i) {
                    Character ch = word.charAt(i);

                    if (termsBall == null) {
                        termsBall = catalogue.getCatalogue().get(ch);
                    }

                    if (termsBall == null) {
                        break;
                    } else if (i == word.length() - 1) {
                        XdStorageStringTermsLeaf leaf = termsBall.getLeaf();
                        if (leaf != null) {
                            for (Map.Entry<Object, Object> entry : leaf.getObjects().entrySet()) {
                                hitsBuilder.addObject(entry.getKey(), word, entry.getValue());
                            }
                        }
                    } else {
                        termsBall = termsBall.getChildren().get(ch);
                    }
                }

                termsBall = null;
            }
        }
        return hitsBuilder.build();
    }

    // TODO(47-FTS, HIGH): update/delete = the EMPTY stubs — the stale tokens stay
    //  in the trie FOREVER (the deleted/changed words = searchable = the false
    //  positives = the F5-saga's stale-postings poison, the design §5.2: the old
    //  OUT + the new IN). The trie removal = the char-by-char walk to the leaf +
    //  the tf decrement, the empty-node pruning at zero.

    public void insert(Object object) throws XdStorageException {
        XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(object.getClass());
        Object objectId = clInfo.getIdField().get(object);

        XdStorageFullTextAnalyzer analyzer = XdStorageFullTextAnalyzer.getInstance();
        XdStorageStringTermsCatalogue catalogue = getOrCreateTermsCatalogue();

        for (XdStorageObjectField field : clInfo.getFtsFields().values()) {

            XdStorageStringTermsBall termsBall = null;

            // split text to tokens
            List<String> words = analyzer.analyze(field.get(object));
            for (String word : words) {
                // check each token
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

                termsBall = null;
            }
        }
    }

    public void update(Object oldObject, Object newObject) throws XdStorageException {
        delete(oldObject);
        insert(newObject);
    }

    public void delete(Object object) throws XdStorageException {
        XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(object.getClass());
        Object objectId = clInfo.getIdField().get(object);

        XdStorageFullTextAnalyzer analyzer = XdStorageFullTextAnalyzer.getInstance();
        XdStorageStringTermsCatalogue catalogue = getOrCreateTermsCatalogue();

        for (XdStorageObjectField field : clInfo.getFtsFields().values()) {

            XdStorageStringTermsBall termsBall = null;

            // split text to tokens
            List<String> words = analyzer.analyze(field.get(object));
            for (String word : words) {
                // check each token
                for (int i = 0; i < word.length(); ++i) {
                    Character ch = word.charAt(i);
                    if (termsBall == null) {
                        termsBall = catalogue.getOrCreateTermsBall(storage, ch);
                        continue;
                    }

                    // unregister document
                    if (i == word.length() - 1) {
                        XdStorageStringTermsLeaf termsLeaf = termsBall.getOrCreateTermsLeaf(storage, ch);
                        termsLeaf.removeObject(storage, objectId, object);
                    } else {
                        termsBall = termsBall.getOrCreateTermsBall(storage, ch);
                    }
                }

                termsBall = null;
            }
        }
    }

    private XdStorageStringTermsCatalogue getOrCreateTermsCatalogue() throws XdStorageException {
        if (catalogueReference.get() == null) {
            lock.lock();
            try {
                if (catalogueReference.get() == null) {
                    if (catalogueReference.compareAndSet(null, new XdStorageStringTermsCatalogue())) {
                        storage.save(catalogueReference.get());
                    }
                }
            } finally {
                lock.unlock();
            }
        }
        return catalogueReference.get();
    }
}
