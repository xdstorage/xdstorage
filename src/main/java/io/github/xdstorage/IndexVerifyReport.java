/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR
 * CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package io.github.xdstorage;

import java.util.ArrayList;
import java.util.List;

/**
 * E11 (docs/tasks/2.3.0/08): the records-vs-index-entries parity report of
 * {@link IXdFileStorage#verifySearchIndex(Class, String)} — the read-only comparison
 * answering «does this index answer every record the storage serves, and nothing
 * else?».
 *
 * <ul>
 *   <li>{@code records} — how many records the storage serves for the class;</li>
 *   <li>{@code entries} — how many entries the index's search tree holds;</li>
 *   <li>{@code missing} — the record ids the index does NOT answer (a record without
 *   its entry: the index is stale or the entry was lost);</li>
 *   <li>{@code stale} — the ids the index answers WITHOUT a record behind them (an
 *   entry whose record is gone — the deleted-record residue or the damage).</li>
 * </ul>
 * An empty {@code missing}/{@code stale} pair with equal counts = the index is in
 * parity with the records. Engine-internal shape, part of the public surface since
 * E11.
 */
public final class IndexVerifyReport {

    private final String className;
    private final String indexName;
    private final long records;
    private final long entries;
    private final List<Object> missing;
    private final List<Object> stale;

    /** The IndexVerifyReport. */
    public IndexVerifyReport(final String className, final String indexName, final long records,
            final long entries, final List<Object> missing, final List<Object> stale) {
        this.className = className;
        this.indexName = indexName;
        this.records = records;
        this.entries = entries;
        this.missing = missing == null ? new ArrayList<>() : new ArrayList<>(missing);
        this.stale = stale == null ? new ArrayList<>() : new ArrayList<>(stale);
    }

    /** The getClassName. */
    public String getClassName() {
        return className;
    }

    /** The getIndexName. */
    public String getIndexName() {
        return indexName;
    }

    /** The getRecords. */
    public long getRecords() {
        return records;
    }

    /** The getEntries. */
    public long getEntries() {
        return entries;
    }

    /** The record ids the index does not answer. */
    public List<Object> getMissing() {
        return new ArrayList<>(missing);
    }

    /** The ids the index answers without a record behind them. */
    public List<Object> getStale() {
        return new ArrayList<>(stale);
    }

    /** Whether the index is in parity with the records (no missing, no stale). */
    public boolean isInParity() {
        return missing.isEmpty() && stale.isEmpty();
    }

    @Override
    public String toString() {
        return "index '" + indexName + "' of " + className + ": records=" + records + " entries="
                + entries + " missing=" + missing + " stale=" + stale;
    }
}
