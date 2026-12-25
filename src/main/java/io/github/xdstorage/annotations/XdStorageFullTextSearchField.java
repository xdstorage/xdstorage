package io.github.xdstorage.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Marks the entity field as the full-text-searchable (the presence = the FTS
 *  flag itself; the per-field weights = the phase-2 BM25F decision,
 *  FULLTEXT-SEARCH-DESIGN.md §2). */
@Target(value = ElementType.FIELD)
@Retention(value = RetentionPolicy.RUNTIME)
// TODO(49-FTS, DESIGN): v1 cut — the `index()` param is unclear (the name of what?)
//  REMOVE it (the annotation presence = the fulltext flag itself; the per-field
//  weights = the phase-2 BM25F decision, see FULLTEXT-SEARCH-DESIGN.md §2).
//  Also add: the String-collection fields (List<String>/Set<String>) = the elements
//  indexed per-element (the maintainer's spec — the tags field is the prime case).
public @interface XdStorageFullTextSearchField {

    /** 47 FTS: the reserved name slot for the multi-index future (v1 = the single
     *  global FTS index per storage; the facade ignores it). The default "" = the
     *  annotation is usable bare — the revealer test caught the missing default
     *  (the annotation was unusable without the explicit index).
     * @return the reserved index name (the unused v1 slot)
     */
    String index() default "";

    /** 74 FTSCALE L1: the indexed-prefix limit — only the FIRST {@code maxChars}
     *  characters of the field's text join the index (cut back to the last
     *  whitespace so no half-word stem pollutes the roots). The default 0 = the
     *  unlimited field (the whole text indexed). WHY: the catalogue write cost
     *  scales with the indexed text — a note-shaped body of millions of chars
     *  taxes every write; the prefix keeps the head-of-note vocabulary (the real
     *  user's measured trade: the 15% prefix ≈ the same first-place search
     *  quality). The honesty: {@code fullTextStatus} names the truncated fields,
     *  a hit resolved from a document whose text exceeded the prefix carries
     *  {@code indexedPartial=true} (the mid-body matches may be missing — load
     *  the document for the full text).
     * @return the indexed-prefix character limit (0 = the whole text)
     */
    int maxChars() default 0;
}
