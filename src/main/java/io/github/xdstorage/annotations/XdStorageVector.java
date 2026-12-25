package io.github.xdstorage.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 86 VECTOR: marks a {@code byte[]} field as a semantic-search vector.
 *
 * <p>The bytes = float32 little-endian, {@code dimensions} × 4, produced by
 * the APPLICATION's embedding model (the engine NEVER computes the
 * embeddings — the model is the application's concern). The bytes ride the
 * content-addressed blob store (the same routing as {@link XdStorageBlob}):
 * the record YAML carries the SHA-256 hash, the vector = dim × 4 binary
 * (a 1536-dim vector = 6 KB, not a base64 wall), the dedup free.</p>
 *
 * <p>The search: the per-class vector index answers the exact cosine kNN
 * ({@code findNearest(Class, float[], k, tx)}). The dimension guard: a
 * query whose length ≠ {@code dimensions} refuses by name.</p>
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface XdStorageVector {

    /** The vector's dimensionality — the application's embedding model's
     *  output size (e.g. 1536). The queries of any other length refuse.
     * @return the required vector dimensionality
     */
    int dimensions();
}
