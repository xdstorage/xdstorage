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

/** A per-object callback for streaming scans: {@code IXdFileStorage.watch(cl, watcher)}
 * feeds every object visible in the transaction's snapshot to {@link #watch(Object)}
 * without materializing the whole result collection. Throwing from the callback fails
 * the scan.
 *
 * @param <T> the entity class the watcher observes */
public interface IXdStorageWatcher<T> {

    /**
     * Called once per object of the watched class.
     *
     * @param object the snapshot-visible object (do not mutate its stored state; use the
     *               storage API for changes)
     */
    void watch(T object);
}
