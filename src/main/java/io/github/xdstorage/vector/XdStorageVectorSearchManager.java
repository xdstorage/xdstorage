package io.github.xdstorage.vector;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStorageVectorHit;
import io.github.xdstorage.blob.XdStorageBlobStore;
import io.github.xdstorage.utils.XdStorageClassInfo;
import io.github.xdstorage.utils.XdStorageObjectField;
import io.github.xdstorage.utils.XdStorageObjectUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 86 VECTOR: the semantic search manager — the index maintenance on the write
 * path and the exact cosine kNN on the read path.
 *
 * <p>THE MODEL-AGNOSTIC CONTRACT: the engine never computes the embeddings —
 * the application produces the vectors with its own model; the manager stores
 * the refs (composite key → blob hash), reads the vectors through the blob
 * store and ranks by the cosine. THE DIMENSION GUARD: a query whose length
 * differs from the field's declared dimensions refuses by name.</p>
 */
public class XdStorageVectorSearchManager {

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(XdStorageVectorSearchManager.class);

    private final IXdFileStorage storage;
    private final String folder;

    /** Creates the manager over the storage's vector-index namespace.
     * @param storage the file-storage backend
     * @param folder  the namespace folder holding the index objects
     */
    public XdStorageVectorSearchManager(final IXdFileStorage storage, final String folder) {
        this.storage = storage;
        this.folder = folder;
    }

    /** The class's vector field (v1: the first @XdStorageVector field; the
      * @return the vector field of
      * @param clInfo the cl info
     *  multi-vector classes = the later increment). Null = no vector field. */
    public static XdStorageObjectField vectorFieldOf(final XdStorageClassInfo clInfo) {
        for (final XdStorageObjectField field : clInfo.getFields().values()) {
            if (field.getFieldInfo().getVectorDimensions() > 0) {
                return field;
            }
        }
        return null;
    }

    /** THE WRITE HOOK (the save path): registers/refreshes the record's vector
     *  entry (the key → the hash of the current bytes). The bytes are live on
     *  the saved instance (the eager blob load materialises them back).
     * @param object the saved record instance carrying the vector field
     * @throws io.github.xdstorage.exceptions.XdStorageException
     *         if the storage operation fails
     */
    public void indexObject(final Object object) throws io.github.xdstorage.exceptions.XdStorageException {
        try {
            indexObjectInternal(object);
        } catch (final io.github.xdstorage.exceptions.XdStorageException honest) {
            throw honest;
        } catch (final Exception failure) {
            throw new io.github.xdstorage.exceptions.XdStorageException(
                    "86 VECTOR: the index maintenance failed: " + failure.getMessage(), failure);
        }
    }

    private void indexObjectInternal(final Object object) throws Exception {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(object.getClass());
        final XdStorageObjectField field = vectorFieldOf(clInfo);
        if (field == null) {
            return;   // no vector field — nothing to index (the guard keeps the plain saves index-free)
        }
        final Object idValue = clInfo.getIdField().get(object);
        final byte[] bytes = (byte[]) field.field.get(object);
        if (bytes == null || bytes.length == 0) {
            return;   // no vector yet — the record answers nothing in the semantic search
        }
        final String hash = blobStore().hashOf(bytes);
        final XdStorageVectorIndex index = loadOrCreateIndex(
                XdStorageObjectUtils.getEntityClass(object.getClass()), clInfo);
        index.getEntries().put(io.github.xdstorage.fts.index.XdStorageStringTermsLeaf
                .postingKey(XdStorageObjectUtils.getEntityClass(object.getClass()).getName(), idValue), hash);
        storage.update(index);
    }

    /** THE DELETE HOOK: drops the record's entry (the update self-heals via
      * @param object the object
      * @throws io.github.xdstorage.exceptions.XdStorageException
     *         if the storage operation fails
     *  indexObject's put). */
    public void removeIndexEntry(final Object object) throws io.github.xdstorage.exceptions.XdStorageException {
        try {
            removeIndexEntryInternal(object);
        } catch (final Exception failure) {
            throw new io.github.xdstorage.exceptions.XdStorageException(
                    "86 VECTOR: the index cleanup failed: " + failure.getMessage(), failure);
        }
    }

    private void removeIndexEntryInternal(final Object object) throws Exception {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(object.getClass());
        final XdStorageObjectField field = vectorFieldOf(clInfo);
        if (field == null) {
            return;
        }
        final Object idValue = clInfo.getIdField().get(object);
        final XdStorageVectorIndex index = peekIndex(XdStorageObjectUtils.getEntityClass(object.getClass()));
        if (index == null) {
            return;
        }
        final String key = io.github.xdstorage.fts.index.XdStorageStringTermsLeaf
                .postingKey(XdStorageObjectUtils.getEntityClass(object.getClass()).getName(), idValue);
        if (index.getEntries().remove(key) != null) {
            storage.update(index);
        }
    }

    /** THE QUERY: the exact cosine kNN over the class's vectors. The query
     *  length must equal the field's declared dimensions (the named refusal).
     * @param cl    the entity class whose vector field is searched
     * @param query the query vector (the length must match the field's dimensions)
     * @param k     the maximum hit count to return
     * @param tx    the transaction scoping the read
     * @return the nearest hits in the ascending distance order
     * @throws java.lang.Exception if the query vector does not match the declared dimensions
     */
    public List<XdStorageVectorHit> findNearest(final Class<?> cl, final float[] query, final int k,
                                                final IXdStorageTransaction tx)
            throws Exception {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
        final XdStorageObjectField field = vectorFieldOf(clInfo);
        final List<XdStorageVectorHit> empty = new ArrayList<>();
        if (field == null) {
            return empty;   // the class carries no vectors — the honest empty
        }
        final int dims = field.getFieldInfo().getVectorDimensions();
        if (query == null || query.length != dims) {
            throw new io.github.xdstorage.exceptions.XdStorageException("86 VECTOR: the query vector has "
                    + (query == null ? 0 : query.length) + " dimensions, but " + cl.getSimpleName()
                    + "'s vector field declares " + dims + " — the dimension guard refuses");
        }
        final XdStorageVectorIndex index = peekIndex(XdStorageObjectUtils.getEntityClass(cl));
        if (index == null || index.getEntries().isEmpty()) {
            return empty;
        }
        if (index.getDimensions() != dims) {
            // the stale index from an earlier shape — rebuild on the fly
            index.setDimensions(dims);
        }
        final XdStorageBlobStore blobs = blobStore();
        // the exact kNN: the bounded best-k insertion (the no-sort scan)
        final List<Scored> best = new ArrayList<>();
        final IXdStorageTransaction readTx = tx != null ? tx : storage.beginTransaction(60_000L);
        final boolean ownTx = tx == null;
        try {
            for (final Map.Entry<String, String> entry : index.getEntries().entrySet()) {
                final byte[] bytes;
                try {
                    bytes = blobs.read(entry.getValue());
                } catch (final java.io.IOException blobFailure) {
                    // the missing blob (the sweep raced the index?) — skip loudly, the
                    // fts-rebuild-style heal: the next save of that record re-registers
                    log.warn("86 VECTOR: the vector blob missing for " + entry.getKey()
                            + " — skipped (re-save heals)");
                    continue;
                }
                if (bytes.length != dims * 4) {
                    log.warn("86 VECTOR: the vector byte length " + bytes.length + " ≠ dims×4 for "
                            + entry.getKey() + " — skipped");
                    continue;
                }
                final float[] vector = toFloats(bytes, dims);
                final double similarity = cosine(query, vector);
                insertBest(best, k, new Scored(entry.getKey(), similarity));
            }
        } finally {
            if (ownTx) {
                storage.rollbackTransaction(readTx);
            }
        }
        // the records materialize in the rank order (the best = the descending list's head)
        final List<XdStorageVectorHit> hits = new ArrayList<>();
        for (int i = 0; i < best.size(); i++) {
            final Scored scored = best.get(i);
            final String postingId = io.github.xdstorage.fts.index.XdStorageStringTermsLeaf.postingId(scored.key);
            final Object record = storage.load(cl, parseId(cl, postingId), readTx);
            if (record == null) {
                continue;   // the deleted record's entry lingers until its delete hook — skipped
            }
            hits.add(new XdStorageVectorHit(scored.key, scored.score, record));
        }
        return hits;
    }

    /** The rebuild at the open/first query — walks the class's records and
     *  registers every vector-carrying one. Used when the index resource is
     *  absent (the pre-vector bases) or the class changed shape.
     * @param tx the transaction scoping the rebuild walk
     * @throws java.lang.Exception if the index rebuild fails
      * @param cl the cl
     */
    public void rebuildIndex(final Class<?> cl, final IXdStorageTransaction tx)
            throws Exception {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
        final XdStorageObjectField field = vectorFieldOf(clInfo);
        if (field == null) {
            return;
        }
        final XdStorageVectorIndex index = loadOrCreateIndex(
                XdStorageObjectUtils.getEntityClass(cl), clInfo);
        index.getEntries().clear();
        final XdStorageBlobStore blobs = blobStore();
        for (final Object record : storage.load(cl, r -> true, tx)) {
            final Object idValue = clInfo.getIdField().get(record);
            final byte[] bytes = (byte[]) field.field.get(record);
            if (bytes == null || bytes.length == 0) {
                continue;
            }
            index.getEntries().put(io.github.xdstorage.fts.index.XdStorageStringTermsLeaf
                            .postingKey(XdStorageObjectUtils.getEntityClass(record.getClass()).getName(), idValue),
                    blobs.hashOf(bytes));
        }
        storage.update(index);
    }

    // ---------------------------------------------------------------- the internals

    private static final class Scored {
        final String key;
        final double score;

        Scored(final String key, final double score) {
            this.key = key;
            this.score = score;
        }
    }

    /** The bounded best-k insertion: keeps the list sorted desc, capped at k. */
    private static void insertBest(final List<Scored> best, final int k, final Scored candidate) {
        if (best.size() == k && candidate.score <= best.get(k - 1).score) {
            return;
        }
        int pos = best.size();
        while (pos > 0 && best.get(pos - 1).score < candidate.score) {
            pos--;
        }
        best.add(pos, candidate);
        if (best.size() > k) {
            best.remove(best.size() - 1);
        }
    }

    static double cosine(final float[] a, final float[] b) {
        double dot = 0, normA = 0, normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
            normA += (double) a[i] * a[i];
            normB += (double) b[i] * b[i];
        }
        if (normA == 0 || normB == 0) {
            return 0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    static float[] toFloats(final byte[] bytes, final int dims) {
        final ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        final float[] out = new float[dims];
        for (int i = 0; i < dims; i++) {
            out[i] = buf.getFloat();
        }
        return out;
    }

    /** The vector bytes back from the floats (the application-side helper shape;
      * @param vector the vector
      * @return the floats to bytes
     *  the pins use it to compose the test vectors). */
    public static byte[] floatsToBytes(final float[] vector) {
        final ByteBuffer buf = ByteBuffer.allocate(vector.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (final float v : vector) {
            buf.putFloat(v);
        }
        return buf.array();
    }

    private static Object parseId(final Class<?> cl, final String postingId) {
        final XdStorageClassInfo clInfo = XdStorageObjectUtils.getClassInfo(cl);
        final Class<?> idType = clInfo.getIdField().field.getType();
        if (idType == Long.class || idType == long.class) {
            return Long.valueOf(postingId);
        }
        if (idType == Integer.class || idType == int.class) {
            return Integer.valueOf(postingId);
        }
        return postingId;
    }

    private XdStorageBlobStore blobStore() {
        return XdStorageBlobStore.forFolder(folder);
    }

    private XdStorageVectorIndex peekIndex(final Class<?> entityClass) throws Exception {
        return storage.load(XdStorageVectorIndex.class, XdStorageVectorIndex.idFor(entityClass));
    }

    private XdStorageVectorIndex loadOrCreateIndex(final Class<?> entityClass,
                                                   final XdStorageClassInfo clInfo) throws Exception {
        XdStorageVectorIndex index = storage.load(XdStorageVectorIndex.class,
                XdStorageVectorIndex.idFor(entityClass));
        if (index == null) {
            index = new XdStorageVectorIndex();
            index.setId(XdStorageVectorIndex.idFor(entityClass));
            index.setDimensions(vectorFieldOf(clInfo).getFieldInfo().getVectorDimensions());
            storage.save(index);
        }
        return index;
    }
}
