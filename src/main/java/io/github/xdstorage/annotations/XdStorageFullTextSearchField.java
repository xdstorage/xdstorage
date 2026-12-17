package io.github.xdstorage.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(value = ElementType.FIELD)
@Retention(value = RetentionPolicy.RUNTIME)
// TODO(49-FTS, DESIGN): v1 cut — the `index()` param is unclear (the name of what?)
//  REMOVE it (the annotation presence = the fulltext flag itself; the per-field
//  weights = the phase-2 BM25F decision, see FULLTEXT-SEARCH-DESIGN.md §2).
//  Also add: the String-collection fields (List<String>/Set<String>) = the elements
//  indexed per-element (the maintainer's spec — the tags field is the prime case).
public @interface XdStorageFullTextSearchField {

    String index();
}
