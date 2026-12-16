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
 * The FTS state for a class (design §2 + the MODEL.yaml stamps).
 * state = BUILT | STALE (the analyzer/generation mismatch — the searches refuse
 * naming fts-build) | MISSING; + the generation, the recordCount.
 */
public final class XdStorageFullTextStatus {

    public enum State { BUILT, STALE, MISSING; }

    private final State state;
    private final int generation;
    private final long recordCount;
    private final List<String> fields;

    public XdStorageFullTextStatus(State state, int generation, long recordCount, List<String> fields) {
        this.state = state;
        this.generation = generation;
        this.recordCount = recordCount;
        this.fields = fields == null
                ? java.util.Collections.emptyList()
                : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(fields));
    }

    public State getState() { return state; }
    public int getGeneration() { return generation; }
    public long getRecordCount() { return recordCount; }
    public List<String> getFields() { return fields; }

    @Override
    public String toString() {
        return "FTSStatus{" + state + ", gen=" + generation + ", records=" + recordCount + ", fields=" + fields + "}";
    }
}
