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

/** The SPI no-op generator: the default of
 * {@code @XdStorageObjectFieldProperties#idGeneratorClass()} and the marker for "no
 * custom generator configured" — it returns {@code null} and is never used as a real
 * generator. */
public class XdStorageDummyIdGenerator implements IXdStorageIdGenerator {

    /** Instantiation only through the reflective path that resolves the annotation default. */
    public XdStorageDummyIdGenerator() {
    }

    /** Always returns {@code null} — this generator never assigns ids. */
    @Override
    public Object generate(final Class<?> cl, final IXdStorage storage, final IXdStorageTransaction transaction) throws
            XdStorageException {
        return null;
    }
}
