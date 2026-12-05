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

package io.github.xdstorage.index;

/**
 * The physical structure of a class id index — how the engine routes an object id to the
 * data fragment holding its record. The structure determines the persistence layout of the
 * id-index resource ({@code XdStorageHashIndexRecord} entries versus a persisted B+tree
 * object) and the cost profile of lookups and scans.
 */
public enum XdStorageIndexType {

    /**
     * Hash id index: a lock-free in-memory id {@code ->} data-fragment map persisted as
     * {@code XdStorageHashIndexRecord} entries — constant-time point lookups, full-walk
     * scans.
     */
    Hash,

    /**
     * B+tree id index: ids live in the leaves of a persisted B+tree object, giving ordered
     * traversal and range scans in addition to point lookups.
     */
    BTree;

}
