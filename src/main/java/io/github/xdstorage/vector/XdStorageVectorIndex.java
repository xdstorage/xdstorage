package io.github.xdstorage.vector;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageMachineObject;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 86 VECTOR: the per-class vector index — the machine-object registry that
 * maps the record's composite posting key ({@code fqcn#id}) to the blob hash
 * carrying its vector bytes. THE VECTORS THEMSELVES live in the blob store
 * (the 82 side files) — the index holds only the refs, so a save touches
 * this document without any vector payload (the write amplification lesson
 * of the FTS catalogue applied from day one).
 *
 * <p>The search scans the registry entries, reads the vectors through the
 * blob store and ranks by the cosine — the exact kNN. The honest scale:
 * comfortable to ~20-50k vectors; beyond = the approximate-index round.</p>
 */
@XdStorageMachineObject
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
public class XdStorageVectorIndex {

    /** The deterministic id prefix — the full id = the prefix + the class's
     *  simple name (one index per entity class). */
    public static final String ID_PREFIX = "vector-index-";

    /** The no-arg constructor the engine's reflective load and the manager's
     *  fresh-index creation require. */
    public XdStorageVectorIndex() {
    }

    @XdStorageObjectId
    private String id;

    /** composite key ({@code fqcn#id}) → the blob hash of the vector bytes. */
    private Map<String, String> entries = new ConcurrentHashMap<>();

    /** The declared dimensionality (the field's @XdStorageVector dimensions) —
     *  the query guard and the byte-layout check. */
    private int dimensions;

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

    /** Returns the entries.
      * @return the entries
     */
    public Map<String, String> getEntries() {
        return entries;
    }

    /** Sets the entries.
      * @param entries the entries
     */
    public void setEntries(Map<String, String> entries) {
        this.entries = entries;
    }

    /** Returns the dimensions.
      * @return the dimensions
     */
    public int getDimensions() {
        return dimensions;
    }

    /** Sets the dimensions.
      * @param dimensions the dimensions
     */
    public void setDimensions(int dimensions) {
        this.dimensions = dimensions;
    }

    /** The deterministic index id for the entity class.
     * @return the ID for
      * @param entityClass the entity class
     */
    public static String idFor(final Class<?> entityClass) {
        return ID_PREFIX + entityClass.getSimpleName();
    }
}
