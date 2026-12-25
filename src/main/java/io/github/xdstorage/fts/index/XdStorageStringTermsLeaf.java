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

    /** The postings = the COMPOSITE class#id key → the document class FQCN
     *  (the plain String map — the cascade-contract compliant; the documents
     *  resolve by the MVCC-consistent load at the query time). 73 SEARCHFIX:
     *  the key used to be the bare objectId — but the id spaces are PER-CLASS
     *  (each class's allocator counts from its own zero), so the two classes'
     *  documents with the equal id collided on the shared root and the second
     *  posting silently REPLACED the first (the pin: FtsDoc#1 eaten by
     *  PlainDoc#1 on the same root). The composite key keeps them apart; the
     *  legacy bare-id keys (the pre-73 catalogues) resolve through the
     *  contains-# fallback in the reader — fts-rebuild re-keys everything. */
    private Map<String, String> documents = new ConcurrentHashMap<>();

    /** Xd storage string terms leaf.
     */
    public XdStorageStringTermsLeaf() {
    }

    /** Xd storage string terms leaf.
      * @param id the ID
     */
    public XdStorageStringTermsLeaf(String id) {
        this.id = id;
    }

    /** Returns the ID.
      * @return the ID
     */
    public String getId() {
        return id;
    }

    /** Sets the ID.
      * @param id the ID
     */
    public void setId(String id) {
        this.id = id;
    }

    /** Returns the words.
      * @return the words
     */
    public Set<String> getWords() {
        return words;
    }

    /** Sets the words.
      * @param words the words
     */
    public void setWords(Set<String> words) {
        this.words = words;
    }

    /** Returns the documents.
      * @return the documents
     */
    public Map<String, String> getDocuments() {
        return documents;
    }

    /** Sets the documents.
      * @param documents the documents
     */
    public void setDocuments(Map<String, String> documents) {
        this.documents = documents;
    }

    /** 73 SEARCHFIX: the composite posting key — the fqcn cannot contain '#',
      * @return the posting key
      * @param objectId the object ID
      * @param entityFqcn the entity fqcn
     *  so the first '#' separates the class from the id. */
    public static String postingKey(final String entityFqcn, final Object objectId) {
        return entityFqcn + "#" + objectId;
    }

    /** 73 SEARCHFIX: the document id out of the posting key — the part after
     *  the first '#'; the legacy bare-id keys (the pre-73 catalogues) = the
     *  whole key.
     * @param key the posting key (the class-id composite or the legacy bare id)
     * @return the document id (the part after the '#', or the whole key)
     */
    public static String postingId(final String key) {
        final int sep = key.indexOf('#');
        return sep >= 0 ? key.substring(sep + 1) : key;
    }

    /** The document embed: the forms join the root's vocabulary, the posting lands.
     *  The in-memory mutation; the caller persists the catalogue once per batch.
     *  The fqcn = THE ENTITY class (not the wrapper — the load() before-image
     *  carries the generated wrapper class, and a wrapper-fqcn posting = the
     *  unresolvable document: the status and the find silently dropped it; the
     *  live-run finding 2026-12-17).
     * @param objectId   the owning record's id
     * @param entityFqcn the entity class name (never the wrapper's)
     * @param forms      the stemmed word forms to index
     */
    public void addDocument(Object objectId, String entityFqcn, Set<String> forms) {
        words.addAll(forms);
        documents.put(postingKey(entityFqcn, objectId), entityFqcn);
    }

    /** The posting removal by the composite key + the legacy fallback: the
     *  pre-73 catalogues keyed the bare id — the same document's legacy entry
     *  (the bare key whose value names the same class) retracts too, so the
     *  upgrade window leaves no double posting behind. Returns true when
     *  anything was removed.
     * @param objectId   the owning record's id
     * @param entityFqcn the entity class name
     * @return true when anything was removed
     */
    public boolean removeDocument(String entityFqcn, Object objectId) {
        boolean removed = documents.remove(postingKey(entityFqcn, objectId)) != null;
        final String legacyKey = String.valueOf(objectId);
        if (entityFqcn.equals(documents.get(legacyKey))) {
            documents.remove(legacyKey);
            removed = true;
        }
        return removed;
    }
}
