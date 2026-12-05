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

import io.github.xdstorage.transaction.IXdStorageTransaction;

/**
 * Base class for insert triggers: implements the two-object {@code IXdStorageTrigger} contract
 * and hands subclasses only the inserted object plus the running transaction. Register a
 * subclass with {@code IXdStorage.registerTrigger(...)}; it fires inside the changing
 * transaction, and a failure rolls that transaction back.
 *
 * @param <T> the entity class the trigger observes
 */
public abstract class XdStorageAbstractInsertTrigger<T> implements IXdStorageTrigger<T> {

    /**
     * Default constructor for subclasses.
     */
    public XdStorageAbstractInsertTrigger() {
    }

    @Override
    public void perform(final T oldObject, final T newObject, final IXdStorageTransaction transaction) {
        perform(newObject, transaction);
    }

    /**
     * Trigger callback, invoked when an object of the observed class is inserted.
     *
     * @param object      the inserted object
     * @param transaction the transaction performing the insert (touching the storage from here
     *                    requires opening and finishing a nested transaction)
     */
    protected abstract void perform(T object, IXdStorageTransaction transaction);
}
