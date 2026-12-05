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

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

/**
 * The persisted Hi-Lo counter record for Integer ids: one record per entity class,
 * its value marking the last id batch the engine handed out (an engine-internal
 * stored entity — not an application API). The no-arg constructor is part of the
 * stored-entity contract: the engine materializes records through it.
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class XdStorageIntegerIdCounterRecord {

    /** Required by the stored-entity contract: the engine materializes records through it. */
    public XdStorageIntegerIdCounterRecord() {
    }

    @XdStorageObjectId
    private Class<?> cl;

    private Integer counter;

    /** The served entity class.
     *
     * @return the entity class this counter record serves (the record's id) */
    public Class<?> getCl() {
        return cl;
    }

    /** Sets the served entity class.
     *
     * @param cl the entity class this record serves */
    public void setCl(final Class<?> cl) {
        this.cl = cl;
    }

    /** The batch boundary.
     *
     * @return the last id batch boundary handed out (Hi-Lo high water mark) */
    public Integer getCounter() {
        return counter;
    }

    /** Advances the batch boundary.
     *
     * @param counter the new batch boundary */
    public void setCounter(final Integer counter) {
        this.counter = counter;
    }
}
