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
 * The phase of a two-phase commit, as tracked in a {@code XdStorageCommitTransactionStateHolder}
 * while the commit runs. The engine's commit path moves a holder through {@link #PREPARING} and
 * {@link #PREPARED} to {@link #FINISHED}; the transaction manager fires the persistence triggers
 * only when it observes {@link #FINISHED}.
 *
 * <p>Engine-internal — not part of the public API.
 */
public enum XdStorageCommitTransactionState {

    /**
     * Phase 1 has started: the changed resources are being locked and are writing their changes
     * (still invisible to other transactions). A failure here aborts the whole commit.
     */
    PREPARING,

    /**
     * Phase 1 finished: every changed resource has recorded its changes; phase 2 (cache cleanup
     * and version confirmation over all registered resources) is next.
     */
    PREPARED,

    /**
     * Declared state for a commit that was rolled back; the current engine commit flow never
     * sets it.
     */
    ROLLEDBACK,

    /**
     * Both phases finished: the transaction's changes are durable and visible to later readers.
     */
    FINISHED,

    /**
     * Declared state for a commit in progress; the current engine commit flow never sets it (it
     * distinguishes the in-commit phases with {@link #PREPARING} and {@link #PREPARED} instead).
     */
    ACTIVE;
}
