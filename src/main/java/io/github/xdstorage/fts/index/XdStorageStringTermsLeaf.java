package io.github.xdstorage.fts.index;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** 47 FTS v2.1 «КОРЕНЬ → ОДНОКОРЕННЫЕ СЛОВА»: the leaf = ONE ROOT (the stem) —
 *  the word forms observed under this root + the document postings. THE POJO:
 *  the leaves serialize inside the catalogue document (the v2 per-node engine
 *  entities = the lazy/cascade/FK minefield — see the catalogue javadoc). */
public class XdStorageStringTermsLeaf {

    /** The ROOT (the stem) — the flat catalogue key, unique per root. */
    private String id;

    /** The same-root word forms observed (the lowercased originals) — the root's
     *  vocabulary, the honest display material (the owner's structure: корень →
     *  однокоренные слова). THE PLAIN HASHSET, NOT newKeySet(): the serializer
     *  records the concrete class (ConcurrentHashMap$KeySetView) and the reader
     *  silently drops it on load — the cold-reopen catalogue rode empty words
     *  (the v2.1 latent bug, surfaced by the 58 index-scope filter which reads
     *  the words on the cold path). The mutations run under the manager's lock. */
    private Set<String> words = new HashSet<>();

    /** The postings = objectId → the document class FQCN (the plain String map —
     *  the cascade-contract compliant; the documents resolve by the MVCC-consistent
     *  load at the query time). */
    private Map<String, String> documents = new ConcurrentHashMap<>();

    public XdStorageStringTermsLeaf() {
    }

    public XdStorageStringTermsLeaf(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public Set<String> getWords() {
        return words;
    }

    public void setWords(Set<String> words) {
        this.words = words;
    }

    public Map<String, String> getDocuments() {
        return documents;
    }

    public void setDocuments(Map<String, String> documents) {
        this.documents = documents;
    }

    /** The document embed: the forms join the root's vocabulary, the posting lands.
     *  The in-memory mutation; the caller persists the catalogue once per batch.
     *  The fqcn = THE ENTITY class (not the wrapper — the load() before-image
     *  carries the generated wrapper class, and a wrapper-fqcn posting = the
     *  unresolvable document: the status and the find silently dropped it; the
     *  live-run finding 2026-12-17). */
    public void addDocument(Object objectId, String entityFqcn, Set<String> forms) {
        words.addAll(forms);
        documents.put(String.valueOf(objectId), entityFqcn);
    }

    /** The posting removal. Returns true when the posting was removed. */
    public boolean removeDocument(Object objectId) {
        return documents.remove(String.valueOf(objectId)) != null;
    }
}
