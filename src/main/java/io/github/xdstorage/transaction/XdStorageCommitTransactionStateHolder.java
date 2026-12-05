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

package io.github.xdstorage.transaction;

/**
 * Mutable holder for the current two-phase-commit phase of one transaction. The manager creates
 * one per commit and hands it to the commit machinery, which advances it phase by phase; the
 * manager reads it back afterwards to learn how far the commit got (triggers fire only on
 * {@code FINISHED}). Not synchronized — one holder serves a single commit.
 *
 * <p>Engine-internal — not part of the public API.
 */
public class XdStorageCommitTransactionStateHolder {

    /** Creates a holder with no commit phase recorded yet. */
    public XdStorageCommitTransactionStateHolder() {
    }

    private XdStorageCommitTransactionState state;

    /**
     * The currently recorded commit phase.
     *
     * @return the phase, or {@code null} before the first {@link #setState}
     */
    public XdStorageCommitTransactionState getState() {
        return state;
    }

    /**
     * Records the commit phase.
     *
     * @param state the phase the commit has reached
     */
    public void setState(XdStorageCommitTransactionState state) {
        this.state = state;
    }
}
