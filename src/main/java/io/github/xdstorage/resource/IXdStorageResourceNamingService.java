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

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.exceptions.XdStorageException;

/**
 * Maps engine entities to their on-disk resource names: the STORAGE-RELATIVE path of the
 * data resource holding an entity's records (policy-dependent — class-shared fragments or
 * one file per object), of an index's resource, and of the class's structure record
 * (PORTREL, docs/tasks/2.2.0/52: the ids carry no folder prefix — {@code data/…},
 * {@code indexes/…}, {@code structure/…}, forward slashes; recorded values therefore
 * never embed the open-time folder spelling). Resolution to a real file goes through
 * {@link #toFileName(Object, Class)}: the implementation joins its one-time absolute
 * anchor of the open folder, re-anchoring any legacy-prefixed value by its tail.
 * Implementations must be stateless and thread-safe. Engine-internal — not part of the
 * public API.
 */
public interface IXdStorageResourceNamingService {

    /**
     * The data resource id for the given entity under the given storage policy: the class's
     * fragment file for {@code StoreAsClassObjects}, the object's individual file for
     * {@code StoreAsSingleObject} (resolved from the object's id or, for a new object,
     * from the passed fragment/objectId hint).
     *
     * @param <T>       the entity class
     * @param policy    the storage policy of the entity class
     * @param cl        the entity class
     * @param object    the entity instance whose id names the file, or {@code null} to
     *                  resolve from {@code objectId} alone
     * @param objectId  the object id (or fragment key) to name the file by when
     *                  {@code object} is {@code null}
     * @return the resource id (a relative file path), or {@code null} when the policy has
     *         no data resource of its own
     * @throws XdStorageException when the entity metadata cannot be resolved
     */
    <T> Object getResourceId(XdStoragePolicy policy, Class<?> cl, T object, Object objectId) throws XdStorageException;

    /**
     * The resource id of a named index of the entity class (its dedicated file under the
     * class's data directory).
     *
     * @param indexName the index name
     * @param policy    the storage policy of the entity class
     * @param cl        the entity class
     * @return the index resource id (a relative file path)
     */
    Object getIndexResourceId(String indexName, XdStoragePolicy policy, Class<?> cl);

    /**
     * The resource id of the entity class's structure record (the class metadata file).
     *
     * @param cl the entity class
     * @return the structure resource id (a relative file path)
     */
    Object getStructureResourceId(Class<?> cl);

    /**
     * The resource id of a relation's foreign-key tree file (the dedicated file under the
     * parent class's index directory, named from the parent class, child class and the
     * parent's referencing field).
     *
     * @param suffix           the FK file kind suffix (e.g. {@code "fk"})
     * @param parentClass      the relation's parent (referencing) class
     * @param childClass       the relation's child (referenced) class
     * @param parentClassField the parent's referencing field name
     * @return the foreign-key resource id (a relative file path)
     */
    Object getForeignKeyResourceId(String suffix, Class<?> parentClass, Class<?> childClass, String parentClassField);

    /**
     * Task 54 (JRNLDATA): the journal directory of the class's DATA layer —
     * {@code data/<Class>/journal/}. ALL of a class's commit journals live here (the
     * fragment journals, the id-index journal, the search-index journals): the index
     * journals are DATA CARRIERS (the sole durable location of the un-checkpointed
     * id→fragment addressability between checkpoints) and belong with the data, not
     * with the index layout.
     *
     * @param cl the entity class
     * @return the data journal directory path string for the class
     */
    Object getDataClassJournalDir(Class<?> cl);

    /**
     * The open folder's resolution anchor (PORTREL): absolute, CWD-independent, computed
     * once at open. Every file resolution joins this anchor to a storage-relative id.
     *
     * @return the anchor path string
     */
    String getStorageAnchor();

    /**
     * Resolves a resource id to the backing file's path inside the OPEN folder (PORTREL):
     * a storage-relative id joins the anchor directly; a legacy value (a prefix ever
     * recorded — an absolute path, a CWD-anchored spelling, a backupTo-rewritten copy
     * path) is cut at its last known {@code <root>/<Class>} boundary and re-anchored —
     * the prefix is discarded untrusted. An unrecognized spelling is returned verbatim
     * (the legacy literal behavior).
     *
     * @param resourceId the recorded id — a fresh storage-relative tail or a legacy string
     * @param cl         the class the resource belongs to (names the boundary for the
     *                   legacy cut); may be {@code null} for the engine resources whose
     *                   ids are always freshly derived
     * @return the backing file path string
     */
    String toFileName(Object resourceId, Class<?> cl);
}
