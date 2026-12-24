package io.github.xdstorage.fts;

import java.util.Collections;
import java.util.List;

/** 47 FTS: the agent-visible full-text index state (the design §2). The trie
 *  design = the INCREMENTAL index (every write embeds; the rebuild-at-open
 *  restores) — so the classic build-state machine collapses to BUILT/MISSING:
 *  BUILT = the trie exists (the catalogue resource present), MISSING = the
 *  class carries no FTS fields or the storage has no trie yet. STALE = the
 *  phase-2 (the analyzer-version stamp). */
/** The FTS indexing status of one class: BUILT = the trie holds the class's
 *  fields (the document count and the truncation limits attached), MISSING = the
 *  class carries no FTS fields or the storage has no trie yet; STALE = the
 *  phase-2 (the analyzer-version stamp). */
public final class XdStorageFullTextStatus {

    /** The indexing state. */
    public enum State {
        /** The trie serves the class's FTS fields. */
        BUILT,
        /** The class carries no FTS fields or the storage has no trie yet. */
        MISSING
    }

    /** The indexed entity class. */
    private final String className;
    /** BUILT or MISSING. */
    private final State state;
    /** The annotated FTS field names. */
    private final List<String> fields;
    /** The DISTINCT documents of this class currently indexed. */
    private final int documentCount;

    /** 74 FTSCALE L1: the indexed-prefix limits (the field name → maxChars) —
     *  empty when every FTS field of the class is unlimited. */
    private java.util.Map<String, Integer> truncatedFields = java.util.Collections.emptyMap();

    /** Builds the status.
     *
     * @param className     the indexed entity class
     * @param state         BUILT or MISSING
     * @param fields        the annotated FTS field names
     * @param documentCount the DISTINCT documents currently indexed
     */
    public XdStorageFullTextStatus(final String className, final State state,
            final List<String> fields, final int documentCount) {
        this.className = className;
        this.state = state;
        this.fields = Collections.unmodifiableList(fields);
        this.documentCount = documentCount;
    }

    /** The indexed entity class.
     *
     * @return the class name
     */
    public String getClassName() {
        return className;
    }

    /** The indexing state.
     *
     * @return BUILT or MISSING
     */
    public State getState() {
        return state;
    }

    /** The annotated FTS field names (empty = the class declares no FTS fields).
     *
     * @return the unmodifiable field names
     */
    public List<String> getFields() {
        return fields;
    }

    /** The DISTINCT documents of THIS class currently indexed (0 = MISSING).
     *
     * @return the document count
     */
    public int getDocumentCount() {
        return documentCount;
    }

    /** 74 FTSCALE L1: the indexed-prefix limits (the field name → maxChars);
     *  empty = every field unlimited.
     *
     * @return the unmodifiable limits map
     */
    public java.util.Map<String, Integer> getTruncatedFields() {
        return truncatedFields;
    }

    /** 74 FTSCALE L1: the status-builder step.
     *
     * @param truncatedFields the indexed-prefix limits (null = the empty map)
     */
    public void setTruncatedFields(final java.util.Map<String, Integer> truncatedFields) {
        this.truncatedFields = truncatedFields == null
                ? java.util.Collections.emptyMap() : java.util.Collections.unmodifiableMap(truncatedFields);
    }

    @Override
    public String toString() {
        return "XdStorageFullTextStatus{" + className + " state=" + state
                + " fields=" + fields + " documents=" + documentCount + '}';
    }
}
