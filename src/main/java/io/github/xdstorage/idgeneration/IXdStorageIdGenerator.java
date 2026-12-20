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

package io.github.xdstorage.idgeneration;

import io.github.xdstorage.IXdStorage;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.transaction.IXdStorageTransaction;

/** The id-generator SPI: assigns primary keys for entities whose
 * {@code @XdStorageObjectFieldProperties} selects {@code CUSTOM_GENERATOR} (or the
 * engine's own built-ins). Implementations need a no-arg constructor or one taking
 * {@code XdStorageServicesLocator} (reflective instantiation).
 *
 * <p>Called inside the save call, within the caller's open transaction. */
public interface IXdStorageIdGenerator {

    /**
     * 62 IDEXTREME: the save path signals that the consecutive auto-id proposals
     * exhausted the collision retry (the stale-counter rewind shape: the persisted
     * Hi-Lo counter sits behind the actual occupied head — the manual burn needed
     * 4+ attempts live). The generators WITH the occupied-probe scan machinery
     * (the Long generator) flip the class into the scan branch: the next
     * generate() probes past the occupied ids and lands a free one. The generators
     * without the machinery (the Integer twin) keep the no-op — the save-path
     * retry + the explicit-id contract remain the recourse.
     *
     * @param cl the entity class whose auto-id proposals kept colliding */
    default void rescanAfterCollisions(final Class<?> cl) {
        // the no-op default: only the scan-capable generators override
    }


    /**
     * Generates the next id for the class.
     *
     * @param cl          the entity class
     * @param storage     the storage asking for the id
     * @param transaction the caller's open transaction (usable for the generator's own
     *                    bookkeeping — open a NESTED transaction for storage writes)
     * @return the generated id (type must match the entity's id field)
     * @throws XdStorageException when the id cannot be generated
     */
    Object generate(Class<?> cl, IXdStorage storage, IXdStorageTransaction transaction) throws XdStorageException;

}
