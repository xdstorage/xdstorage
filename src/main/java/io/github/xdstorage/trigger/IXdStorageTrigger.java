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

package io.github.xdstorage.trigger;

import io.github.xdstorage.resource.XdStorageObjectOperationType;
import io.github.xdstorage.transaction.IXdStorageTransaction;

/** A persistence hook fired by the engine INSIDE the changing transaction when objects
 * of the trigger's class are inserted, updated or deleted. Register with
 * {@code IXdStorage.registerTrigger(...)}. A trigger must work only with the objects
 * handed to it; touching the storage requires opening and finishing its own nested
 * transaction.
 *
 * @param <T> the entity class the trigger observes */
public interface IXdStorageTrigger<T> {

    /**
     * The operation this trigger fires on.
     *
     * @return the operation type (insert/update/delete)
     */
    XdStorageObjectOperationType getType();

    /**
     * The entity class this trigger observes.
     *
     * @return the observed class
     */
    Class<T> getClazz();

    /**
     * If this method works with storage, then this one must start and finish
     * transaction.
     *
     * @param oldObject   the object's state before the change ({@code null} on insert)
     * @param newObject   the object's state after the change ({@code null} on delete)
     * @param transaction the transaction inside which the change is being made
     */
    void perform(T oldObject, T newObject, IXdStorageTransaction transaction);

}
