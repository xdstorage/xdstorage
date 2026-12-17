package io.github.xdstorage.fts;

import java.util.Collections;
import java.util.List;

/** 47 FTS: the agent-visible full-text index state (the design §2). The trie
 *  design = the INCREMENTAL index (every write embeds; the rebuild-at-open
 *  restores) — so the classic build-state machine collapses to BUILT/MISSING:
 *  BUILT = the trie exists (the catalogue resource present), MISSING = the
 *  class carries no FTS fields or the storage has no trie yet. STALE = the
 *  phase-2 (the analyzer-version stamp). */
public final class XdStorageFullTextStatus {

    public enum State { BUILT, MISSING }

    private final String className;
    private final State state;
    private final List<String> fields;
    private final int documentCount;

    public XdStorageFullTextStatus(final String className, final State state,
            final List<String> fields, final int documentCount) {
        this.className = className;
        this.state = state;
        this.fields = Collections.unmodifiableList(fields);
        this.documentCount = documentCount;
    }

    public String getClassName() {
        return className;
    }

    public State getState() {
        return state;
    }

    /** The annotated FTS field names (empty = the class declares no FTS fields). */
    public List<String> getFields() {
        return fields;
    }

    /** The DISTINCT documents of THIS class currently indexed (0 = MISSING). */
    public int getDocumentCount() {
        return documentCount;
    }

    @Override
    public String toString() {
        return "XdStorageFullTextStatus{" + className + " state=" + state
                + " fields=" + fields + " documents=" + documentCount + '}';
    }
}
