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

package io.github.xdstorage.btree;

/**
 * R56SCAN (docs/tasks/2.2.0/23): the resettable viewer contract for the epoch-validated
 * chain walk. A viewer implementing this interface consents to REPLAYS: when the walk's
 * post-walk structure validation detects a concurrent structural change (a split/merge
 * during the traversal), the tree DISCARDS the walked output and calls
 * {@code resetForReplay()} — the implementation must return its state to the fresh
 * start (clear the collected entries, reset the limit counters) — and the tree re-walks
 * the fresh chain. The viewers that do NOT implement this interface receive the legacy
 * behavior: the first walk's output stands (the mixed-structure window is disclosed).
 *
 * <p>The replay is bounded (3 attempts); the final attempt runs under the tree read
 * lock — the structure cannot change under it, so the last walk is always valid and
 * needs no reset.
 */
public interface IXdStorageResetableViewer {

    /**
     * Resets the viewer's state for a fresh replay of the walk (the previous walk's
     * output is discarded by the tree — the implementation clears its collected state).
     */
    void resetForReplay();
}
