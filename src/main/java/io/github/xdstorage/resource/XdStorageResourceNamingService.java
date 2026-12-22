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
import io.github.xdstorage.btree.XdStorageBTree;
import io.github.xdstorage.btree.XdStorageBTreeNode;
import io.github.xdstorage.fts.index.XdStorageStringTermsCatalogue;
import io.github.xdstorage.fts.index.XdStorageStringTermsLeaf;
import io.github.xdstorage.utils.XdStorageObjectIdField;
import io.github.xdstorage.utils.XdStorageObjectUtils;
import io.github.xdstorage.utils.XdStorageRecordedPaths;
import io.github.xdstorage.utils.XdStorageStringUtils;

/**
 * The default naming service: builds resource ids as STORAGE-RELATIVE paths — data
 * resources under {@code data/<Class>/...}, index resources under {@code indexes/<Class>/...},
 * structure records under {@code structure/} — with the configured file suffix, forward
 * slashes always, NO folder prefix (PORTREL, docs/tasks/2.2.0/52). The recorded values
 * (the id-index values, the search record ids) therefore never embed the open-time folder
 * spelling. Resolution to a real file goes through {@link #toFileName(Object, Class)},
 * which joins the one-time absolute anchor of the open folder — and re-anchors any
 * legacy-prefixed value from earlier eras by its tail (the read-compat chain).
 * Stateless after construction and thread-safe.
 *
 * <p>Engine-internal — not part of the public API.</p>
 */
public class XdStorageResourceNamingService implements IXdStorageResourceNamingService {

    private static final String STRUCTURE_DIR = XdStorageRecordedPaths.STRUCTURE_DIR;
    private static final String INDEX_DIR = XdStorageRecordedPaths.INDEX_DIR;
    private static final String DATA_DIR = XdStorageRecordedPaths.DATA_DIR;

    /**
     * The storage folder's anchor: absolute, CWD-independent, computed once at open
     * ({@code toAbsolutePath().normalize()} — no IO, symlinks kept as spelled). Every
     * file resolution joins this anchor to a storage-relative tail.
     */
    private final String storageAnchor;

    private final String fileSuffix;

    /**
     * Builds a naming service rooted at the given storage folder.
     *
     * @param folder     the storage folder (any spelling); normalized once into the anchor
     * @param fileSuffix the file suffix of resource files
     */
    public XdStorageResourceNamingService(final String folder, final String fileSuffix) {
        this.storageAnchor = java.nio.file.Paths.get(folder).toAbsolutePath().normalize().toString();
        this.fileSuffix = fileSuffix;
    }

    /**
     * PORTREL: the recorded-id resolution for the resource holders that keep their own
     * services/id fields (the index, FK and search resources do not share the abstract
     * resource base). Null-safe for the stub-services states — a null naming service
     * keeps the legacy literal behavior.
     *
     * @param naming        the naming service in force, may be {@code null}
     * @param resourceId    the recorded id
     * @param boundaryClass the class naming the legacy cut boundary, may be {@code null}
     * @return the backing file path string
     */
    public static String resolveRecordedFileName(final IXdStorageResourceNamingService naming,
                                                 final Object resourceId, final Class<?> boundaryClass) {
        if (naming == null) {
            return String.valueOf(resourceId);
        }
        return naming.toFileName(resourceId, boundaryClass);
    }

    @Override
    public <T> Object getResourceId(final XdStoragePolicy policy, final Class<?> cl, final T object, final Object
            objectId) {
        Object resourceName = null;

        final XdStorageObjectIdField idField = XdStorageObjectUtils.getClassInfo(cl).getIdField();

        if (object == null) {
            resourceName = getObjectResourceName(policy, cl, null, castObjectIdToString(objectId));
        } else if (idField != null) {
            resourceName = getObjectResourceName(policy, cl, castObjectIdToString(idField.get(object)),
                    castObjectIdToString(objectId));
        }

        return resourceName;
    }

    @Override
    public Object getIndexResourceId(final String indexName, final XdStoragePolicy policy, final Class<?> cl) {
        return INDEX_DIR + "/" + cl.getSimpleName() + "/" + indexName + "." + fileSuffix;
    }

    @Override
    public Object getDataClassJournalDir(final Class<?> cl) {
        return DATA_DIR + "/" + cl.getSimpleName() + "/journal";
    }

    @Override
    public Object getForeignKeyResourceId(String suffix, Class<?> parentClass, Class<?> childClass, String
            parentClassField) {
        String foreignKeyName = parentClass.getSimpleName() + "-" + childClass.getSimpleName() + "-" + parentClassField;
        return INDEX_DIR + "/" + parentClass.getSimpleName() + "/" + foreignKeyName + "-fk" + "." + fileSuffix;
    }

    @Override
    public Object getStructureResourceId(final Class<?> cl) {
        return STRUCTURE_DIR + "/" + cl.getSimpleName() + "." + fileSuffix;
    }

    @Override
    public String getStorageAnchor() {
        return storageAnchor;
    }

    @Override
    public String toFileName(final Object resourceId, final Class<?> cl) {
        final String recorded = String.valueOf(resourceId);
        if (XdStorageRecordedPaths.isStorageRelative(recorded)) {
            return storageAnchor + "/" + recorded;
        }
        final String tail = XdStorageRecordedPaths.stripToTail(recorded, cl == null ? null : cl.getSimpleName());
        if (tail == null) {
            return recorded;   // an unrecognized spelling keeps the legacy literal behavior
        }
        return storageAnchor + "/" + tail;
    }

    private Object getObjectResourceName(final XdStoragePolicy policy, final Class<?> cl, final String objectId, final
            String fragmentId) {
        Object resourceName = null;

        if (isIndexStructureClass(cl)) {
            if (XdStorageStringUtils.isBlank(objectId)) {
                resourceName = INDEX_DIR + "/" + cl.getSimpleName() + "/" + cl.getSimpleName() + "-" + fragmentId
                        + "." + fileSuffix;
            } else {
                resourceName = INDEX_DIR + "/" + cl.getSimpleName() + "/" + cl.getSimpleName() + "-" + objectId + "."
                        + fileSuffix;
            }
        } else if (policy == XdStoragePolicy.StoreAsClassObjects) {
            if (XdStorageStringUtils.isBlank(fragmentId)) {
                resourceName = DATA_DIR + "/" + cl.getSimpleName() + "/" + cl.getSimpleName() + "." + fileSuffix;
            } else {
                resourceName = DATA_DIR + "/" + cl.getSimpleName() + "/" + cl.getSimpleName() + "-" + fragmentId + "."
                        + fileSuffix;
            }
        } else if (policy == XdStoragePolicy.StoreAsSingleObject) {
            if (XdStorageStringUtils.isBlank(objectId)) {
                resourceName = DATA_DIR + "/" + cl.getSimpleName() + "/" + cl.getSimpleName() + "-" + fragmentId + "."
                        + fileSuffix;
            } else {
                resourceName = DATA_DIR + "/" + cl.getSimpleName() + "/" + cl.getSimpleName() + "-" + objectId + "."
                        + fileSuffix;
            }
        }

        return resourceName;
    }

    private static boolean isIndexStructureClass(Class<?> cl) {
        return cl == XdStorageBTree.class || cl == XdStorageBTreeNode.class
                || cl == XdStorageStringTermsCatalogue.class
                || cl == XdStorageStringTermsLeaf.class
                // 74 FTSCALE L2: the delta segment lives beside the catalogue —
                // the machine-object index state, never the application's data tree
                || cl == io.github.xdstorage.fts.index.XdStorageStringTermsDelta.class;
    }

    private String castObjectIdToString(final Object objectId) {
        return objectId == null ? "" : objectId instanceof Class ? ((Class)objectId).getSimpleName() : objectId
                .toString();
    }
}
