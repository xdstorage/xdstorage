/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.xdstorage.search.fts.api;

import java.util.List;

/**
 * A single hit from the full-text search result. The hit granularity = (record, field):
 * a record matching in both 'body' and 'title' = TWO entries (per-field attribution).
 *
 * <p>The record loads through the id-index on demand (the record-by-record philosophy —
 * never the whole record in the answer). The tags = read via the getter
 * (getTags() → List<String>) from the loaded record — the record LOAD happens for
 * the returned hits only (the top-K), never during the ranking.
 *
 * <p>See DESIGN §3 (the result shape).
 */
public final class XdStorageFullTextHit {
    private final String id;
    private final List<String> tags;
    private final String field;
    private final double score;
    private final boolean fuzzy;

    /**
     * @param id the record's id — the load through the id-index on demand
     * @param tags the record's tags field, [] when absent
     * @param field THE FIELD where the hit occurred (the per-field postings)
     * @param score the BM25 rank (the sort key)
     * @param fuzzy the phase 2: the typo-tier match marker
     */
    public XdStorageFullTextHit(String id, List<String> tags, String field, double score, boolean fuzzy) {
        this.id = id;
        this.tags = tags == null
                ? java.util.Collections.emptyList()
                : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(tags));
        this.field = field;
        this.score = score;
        this.fuzzy = fuzzy;
    }

    /** @return the record's id */
    public String getId() { return id; }
    /** @return the record's tags field, [] when absent */
    public List<String> getTags() { return tags; }
    /** @return THE FIELD where the hit occurred */
    public String getField() { return field; }
    /** @return the BM25 rank (the sort key) */
    public double getScore() { return score; }
    /** @return phase 2: the typo-tier match marker */
    public boolean isFuzzy() { return fuzzy; }

    @Override
    public String toString() {
        return "Hit{" + id + "/" + field + "/" + score + (fuzzy ? "/fuzzy" : "") + "}";
    }
}
