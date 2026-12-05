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

package io.github.xdstorage.resource;

/** The read isolation applied to every resource cache of a storage
 * (open-time configuration: {@code XdStorageConfig.builder().isolationLevel(...)},
 * default {@link #SNAPSHOT}). */
public enum XdStorageIsolationLevel {
    /** Repeatable-read/snapshot: a reader that started before another's commit keeps
     * seeing the older version for its whole transaction (the default). */
    SNAPSHOT,
    /** Read committed: a reader always sees the LATEST committed state. */
    READ_COMMITTED
}
