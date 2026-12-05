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

import java.util.Objects;

/**
 * Composite persistent identity of a B+tree index: the indexed entity class plus the index
 * name that distinguishes the several indexes possible over one class. Serves as the
 * {@code @XdStorageObjectId} of the persisted tree object itself; equality and hash code
 * cover both parts.
 *
 * <p>Engine-internal — not part of the public API.</p>
 */
public class XdStorageBTreeId {

    private Class<?> cl;

    private String name;

    /**
     * Default constructor for the persistence layer — an empty, unresolved identity.
     */
    public XdStorageBTreeId() {
        // do nothing
    }

    /**
     * Builds the identity of one index.
     *
     * @param cl   the indexed entity class
     * @param name the index name within that class
     */
    public XdStorageBTreeId(final Class<?> cl, final String name) {
        this.cl = cl;
        this.name = name;
    }

    /**
     * Returns the indexed entity class of this identity.
     *
     * @return the indexed entity class
     */
    public Class<?> getCl() {
        return cl;
    }

    /**
     * Sets the indexed entity class of this identity.
     *
     * @param cl the indexed entity class to set
     */
    public void setCl(Class<?> cl) {
        this.cl = cl;
    }

    /**
     * Returns the index name that distinguishes this index within the entity class.
     *
     * @return the index name within the entity class
     */
    public String getName() {
        return name;
    }

    /**
     * Sets the index name of this identity.
     *
     * @param name the index name to set
     */
    public void setName(String name) {
        this.name = name;
    }

    /**
     * The persisted/live identity name of the entity class: the FQCN of {@code cl} when the
     * live class is set, the restored FQCN otherwise.
     *
     * @return the entity class name, or {@code null} when neither side carries it
     */
    private String clIdentityName() {
        return cl != null ? cl.getName() : null;
    }

    /**
     * BTREEID (docs/tasks/2.3.0/03): identity by the entity class NAME (the FQCN) and the
     * index name — NOT by the {@code Class} object. The {@code Class} identity is
     * classloader-scoped: the same FQCN loaded twice in one JVM (the app redeploy, the
     * plugin isolation, the dual-classloader schema evolution) yields two {@code Class}
     * instances that compare UNEQUAL, and the tree lookups made through one loader's
     * instance missed the identities persisted through the other's — a reopened storage
     * answered empty for an index whose files sat intact on disk. The storage's identity
     * contract is the FQCN (the BUG-B precedent: the structure records carry the type as
     * the name string for exactly this reason); the YAML round-trip already persists the
     * class as its name, so the name-based compare serves BOTH the live and the restored
     * identities with no storage-format change.
     *
     * @param o the reference object to compare against
     * @return {@code true} when the entity class name and the index name both match
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        XdStorageBTreeId that = (XdStorageBTreeId) o;
        return Objects.equals(clIdentityName(), that.clIdentityName()) &&
                Objects.equals(name, that.name);
    }

    /**
     * @return a hash code over the entity class name and the index name
     */
    @Override
    public int hashCode() {
        return Objects.hash(clIdentityName(), name);
    }

    /**
     * {@code "<simple-class-name>-<index-name>"} — the human-readable form of the identity.
     *
     * @return the display form of this identity
     */
    @Override
    public String toString() {
        // BTREEID: null-safe — a restored identity whose Class did not resolve still
        // renders its index name (the resource-id spellings were derived at write time)
        return (cl != null ? cl.getSimpleName() : "<unresolved>") + "-" + name;
    }
}
