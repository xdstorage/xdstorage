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
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.util.UUID;

/** Generates UUID strings ({@code UUID.randomUUID()}) — the generator behind
 * {@code UUID_GENERATOR}; String id fields only. */
public class XdStorageStringIdGenerator implements IXdStorageIdGenerator {

    /** Stateless — one instance serves every class. */
    public XdStorageStringIdGenerator() {
    }

    /** A fresh random UUID string, unique per call. */
    @Override
    public Object generate(final Class<?> cl, final IXdStorage storage, final IXdStorageTransaction transaction) {
        return UUID.randomUUID().toString();
    }
}
