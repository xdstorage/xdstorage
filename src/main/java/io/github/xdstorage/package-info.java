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
 * The public API of XdStorage — the embedder's surface. Everything an application
 * touches lives here: the {@link io.github.xdstorage.IXdStorage}/{@link io.github.xdstorage.IXdFileStorage}
 * contract, the {@link io.github.xdstorage.XdStorageProvider} factory (folder lock,
 * name registry, integrity verify), open-time {@link io.github.xdstorage.XdStorageConfig},
 * and the {@link io.github.xdstorage.XdStoragePolicy} storage policies.
 *
 * <p>Contract rule of thumb: CRUD needs a transaction (bound to the calling thread or
 * passed explicitly); failures throw but never roll back silently; reads answer from
 * the transaction's snapshot. The full operational contract — lifecycle, threading,
 * durability, codegen requirements — is {@code docs/EMBEDDING.md}; the guided tour is
 * {@code README.md} + {@code docs/GUIDE.md}. Every other {@code io.github.xdstorage.*}
 * package is engine machinery and may change between releases.
 */
package io.github.xdstorage;
