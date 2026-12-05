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
 * Primary-key generation: the {@link io.github.xdstorage.idgeneration.IXdStorageIdGenerator}
 * SPI plus the engine's implementations — the persisted Hi-Lo counters for
 * {@code long}/{@code int} ids (transactional batch allocation with prefetch), UUID
 * strings, and the router ({@code XdStorageDefaultIdGenerator}) that maps an id field's
 * {@code XdStorageIdGeneratorType} to its generator. Application code meets this
 * package through {@code @XdStorageObjectFieldProperties}, not directly.
 */
package io.github.xdstorage.idgeneration;
