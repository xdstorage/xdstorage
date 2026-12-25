package io.github.xdstorage.fts.index;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageMachineObject;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 74 FTSCALE L2: THE DELTA SEGMENT — the write-hot companion of
 * {@link XdStorageStringTermsCatalogue}. The per-record FTS writes land HERE
 * (the small document, kilobytes) instead of rewriting the whole base
 * catalogue (megabytes — the write amplification the external load test
 * measured: 16→165 ms per save at 78k records, the 31.6 MB catalogue cloned
 * per write). The search reads BOTH: {@code (base − tombstones) ∪ delta}.
 *
 * <p>THE TOMBSTONES: a retraction cannot mutate the base catalogue (that
 * would restore the amplification) — the delta remembers
 * {@code root → the struck composite posting keys} and the search filters
 * the base postings through it. The tombstones apply to the base once, at
 * the FOLD (the manager merges the delta into the base past the document
 * threshold — one big write amortized over many records).</p>
 *
 * <p>The machine object: never exposed through the describe/data surfaces;
 * the crash-safety: the fold applies the base write FIRST, the delta clear
 * SECOND — a crash between them leaves the document in both sides and the
 * search's collector dedups by the composite key (the next fold heals the
 * persisted state); a crash before it leaves everything in the delta.</p>
 */
@XdStorageMachineObject
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
/** The FTS delta: the in-memory catalogue overlay (the roots, the retractions,
 *  the document count) flushed to the small delta write and folded into the
 *  catalogue on the threshold. */
public class XdStorageStringTermsDelta {

    /** The deterministic id — the load-at-open key (the base catalogue's twin). */
    public static final String FTS_DELTA_ID = "fts-fulltext-catalogue-delta";

    /** The no-arg constructor the engine's reflective load requires. */
    public XdStorageStringTermsDelta() {
    }

    @XdStorageObjectId
    private String id;

    /** The write-hot postings: the stem → the leaf (the same shape as the base's roots). */
    private Map<String, XdStorageStringTermsLeaf> roots = new ConcurrentHashMap<>();

    /** The base-side retractions: the stem → the composite posting keys
     *  ({@code fqcn#id}) the search must skip in the BASE leaves. */
    private Map<String, Set<String>> retracted = new ConcurrentHashMap<>();

    /** The distinct documents embedded into the delta since the last fold —
     *  the manager's fold trigger. */
    private int documentCount;

    /** The persisted identity of the delta resource.
     *
     * @return the delta id
     */
    public String getId() {
        return id;
    }

    /** Sets the persisted identity of the delta resource.
     *
     * @param id the delta id
     */
    public void setId(String id) {
        this.id = id;
    }

    /** The stem → leaf map.
     *
     * @return the roots map
     */
    public Map<String, XdStorageStringTermsLeaf> getRoots() {
        return roots;
    }

    /** Sets the stem → leaf map.
     *
     * @param roots the roots map
     */
    public void setRoots(Map<String, XdStorageStringTermsLeaf> roots) {
        this.roots = roots;
    }

    /** The retracted postings map.
     *
     * @return the retractions map
     */
    public Map<String, Set<String>> getRetracted() {
        return retracted;
    }

    /** Sets the retracted postings map.
     *
     * @param retracted the retractions map
     */
    public void setRetracted(Map<String, Set<String>> retracted) {
        this.retracted = retracted;
    }

    /** The distinct documents embedded since the last fold.
     *
     * @return the document count
     */
    public int getDocumentCount() {
        return documentCount;
    }

    /** Sets the distinct document count.
     *
     * @param documentCount the count
     */
    public void setDocumentCount(int documentCount) {
        this.documentCount = documentCount;
    }

    /** The read-only root lookup. */
    /** The read-only root lookup.
     *
     * @param stem the stemmed term
     * @return the leaf, or null when absent
     */
    public XdStorageStringTermsLeaf getRoot(String stem) {
        return roots.get(stem);
    }

    /** The write-side root lookup — creates the leaf when absent. */
    /** The write-side root lookup — creates the leaf when absent.
     *
     * @param stem the stemmed term
     * @return the leaf (never null after the call)
     */
    public XdStorageStringTermsLeaf getOrCreateRoot(String stem) {
        roots.putIfAbsent(stem, new XdStorageStringTermsLeaf(stem));
        return roots.get(stem);
    }

    /** Records the base-side retraction: the (root, posting key) the search
     *  must skip in the base catalogue until the fold applies it. The value
     *  collections must be INSTANTIABLE (LinkedHashSet, not the
     *  ConcurrentHashMap$KeySetView runtime shape): the writer records the
     *  runtime class, and the reader's fallback for a non-instantiable wrapper
     *  must stay shape-correct — the CCE-pin of 2026-12-23 (Qwen's append_body
     *  crash: the reloaded tombstone values came back as LinkedList where every
     *  consumer checkcasts to Set). */
    /** Retracts one composite posting from the leaf.
     *
     * @param stem               the stemmed term
     * @param compositePostingKey the class#id posting key to retract
     */
    public void retract(String stem, String compositePostingKey) {
        retracted.computeIfAbsent(stem, k -> new java.util.LinkedHashSet<>())
                .add(compositePostingKey);
    }

    /** Drops one posting from the delta's own leaf (the update's direct
     *  retraction — the delta is the truth for its own postings).
     * @param stem       the stemmed term
     * @param entityFqcn the entity class name of the posting
     * @param objectId   the record id of the posting
     * @return true when the delta changed
     */
    public boolean removeDocument(String stem, String entityFqcn, Object objectId) {
        final XdStorageStringTermsLeaf leaf = roots.get(stem);
        return leaf != null && leaf.removeDocument(entityFqcn, objectId);
    }

    /** Drops the tombstoned keys naming the exited class (the open-time
      * @return the strip retracted of
      * @param fqcn the fqcn
     *  hygiene walk — the tombstones of a dead class are dead too). */
    public int stripRetractedOf(String fqcn) {
        int stripped = 0;
        for (final Set<String> keys : retracted.values()) {
            final java.util.Iterator<String> it = keys.iterator();
            while (it.hasNext()) {
                if (it.next().startsWith(fqcn + "#")) {
                    it.remove();
                    stripped++;
                }
            }
        }
        return stripped;
    }

    /** THE TOMBSTONE SHAPE SANITIZER (2026-12-23, the Qwen append_body CCE): the
     *  delta file can carry tombstone values in three shapes — HashSet (the current
     *  writer), the non-instantiable legacy wrappers (the shape-correct reader
     *  fallback heals those) and REAL LinkedLists (a pre-fix session persisted the
     *  old fallback verbatim — an instantiable class, no fallback fires). Every
     *  Set-typed consumer checkcasts, so a List value explodes the first retract.
     *  Called once at the load-at-open: converts every Collection value into a
     *  LinkedHashSet (order-stable, instantiable). Returns the converted count.
     * @return the number of the values converted
     */
    public int normalizeRetractedShapes() {
        int converted = 0;
        for (final Map.Entry<String, Set<String>> entry : retracted.entrySet()) {
            final Object value = entry.getValue();
            if (value instanceof Collection && !(value instanceof Set)) {
                entry.setValue(new java.util.LinkedHashSet<>((Collection<String>) value));
                converted++;
            }
        }
        return converted;
    }
}
