package io.github.xdstorage.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 82 BLOB: marks a {@code byte[]} field as a binary large object.
 *
 * <p>The engine stores the bytes in a content-addressed side file
 * ({@code blobs/<sha256>}) and persists the hash reference in the record's
 * YAML field — the record file stays human-readable (a short hash, not a
 * base64 wall). The deduplication = free: the same bytes in two records
 * = one blob file (the content addressing).</p>
 *
 * <p>The {@code mimeType} = a documentation hint (the engine does not use
 * it for the storage). The {@code lazy} flag controls the load behaviour:
 * {@code true} = the bytes are read from the blob file on the first getter
 * call (the memory-friendly for the large blobs); {@code false} (the default)
 * = the bytes are materialised during the record load.</p>
 *
 * <p>The maximum blob size = 10 MB (the engine's guard — larger byte[]
 * values throw on save).</p>
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface XdStorageBlob {

    /** The documentation hint: the content MIME type (e.g. "image/png").
     *  Not used by the engine for the storage or the search.
     * @return the documentation MIME type hint
     */
    String mimeType() default "";

    /** The load mode: true = lazy (the bytes are read on the first getter
     *  call); false (the default) = eager (the bytes are materialised during
     *  the record load). The lazy = the memory-friendly for the large blobs.
     * @return whether the blob bytes load lazily
     */
    boolean lazy() default false;
}
