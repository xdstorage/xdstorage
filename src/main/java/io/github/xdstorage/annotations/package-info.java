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

/**
 * The entity-mapping annotations: how application classes become stored entities.
 * {@code @XdStorageObjectId} marks the primary key (mandatory on every stored class);
 * {@code @XdStorageObjectPolicy} chooses where records live (embedded / one-file-per-object /
 * class-batched); {@code @XdStorageObjectSearchIndex} + {@code @XdStorageObjectChildSearchIndex}
 * declare the indexes behind query loads; {@code @XdStorageObjectIdIndexType} picks the
 * id index structure; {@code @XdStorageObjectFieldProperties} tunes fields and id
 * generation; {@code @XdStorageParentObject} and {@code @XdStorageLoadByGetMethod}
 * control graph reconstruction; {@code @XdStorageAutoSave} cascades child saves.
 *
 * <p>Annotations are read at runtime (RUNTIME retention) by the class-metadata scanner;
 * they carry no behavior of their own.
 */
package io.github.xdstorage.annotations;
