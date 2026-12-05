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

package io.github.xdstorage.serialization;

/**
 * Serialization SPI: pairs an {@link IXdStorageObjectsReader} with an
 * {@link IXdStorageObjectsWriter} for one on-disk {@link FilesFormat}. This is the
 * extension point that lets a storage plug its own codec (the engine ships the XML
 * {@code XdStorageDefaultIOFactory} and the YAML {@code XdStorageYamlIOFactory}).
 *
 * <p>Implementations must be thread-safe: one factory instance is shared by all worker
 * threads of a storage, while the produced readers/writers are typically confined to
 * the calling thread. Engine-internal — not part of the public API.</p>
 */
public interface IXdStorageIOFactory {

    /**
     * Returns the reader used to demarshal resource files of this format.
     *
     * @return an {@link IXdStorageObjectsReader} for this factory's format
     */
    IXdStorageObjectsReader newInstanceReader();

    /**
     * Returns the writer used to marshal resource files of this format.
     *
     * @return an {@link IXdStorageObjectsWriter} for this factory's format
     */
    IXdStorageObjectsWriter newInstanceWriter();
}
