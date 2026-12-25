package io.github.xdstorage;

/**
 * 86 VECTOR: one semantic-search answer — the record, its cosine similarity
 * to the query (1.0 = the identical direction, 0.0 = the orthogonal), and the
 * composite posting key ({@code fqcn#id}) for the diagnostics.
 */
public class XdStorageVectorHit {

    private final String key;
    private final double score;
    private final Object object;

    /** Creates the hit: one vector-search result row.
     * @param key    the record id of the hit vector
     * @param score  the cosine similarity (the higher = the closer)
     * @param object the loaded record instance
     */
    public XdStorageVectorHit(final String key, final double score, final Object object) {
        this.key = key;
        this.score = score;
        this.object = object;
    }

    /** The composite posting key ({@code fqcn#id}).
     * @return the key
     */
    public String getKey() {
        return key;
    }

    /** The cosine similarity 0.0..1.0 (1.0 = the identical direction).
     * @return the score
     */
    public double getScore() {
        return score;
    }

    /** The live record.
     * @return the object
     */
    public Object getObject() {
        return object;
    }
}
