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

package io.github.xdstorage.code;

/**
 * Contract of the generated unmodifiable wrapper — the read-only wrapper subclass the
 * engine hands out for snapshot/MVCC views of stored entities (and for the
 * infrastructure base class via {@code XdStorageUnmodifiableXdStorageObjectWrapperClassCodeGenerator}).
 * Generated mutators reject or roll back any modification attempt.
 *
 * <p>Implementations are produced by the unmodifiable code generators — at build time into
 * the application's classes, or at runtime; {@code XdStorageDummyUnmodifiableWrapper} is
 * the stand-in used only where a wrapper's generation is in progress on this thread.
 * Stateless per instance.
 * Engine-internal — not part of the public API.</p>
 */
public interface IXdStorageUnmodifiableWrapper {

    /**
     * Внутренний (завернутый) объект обертки. Позволяет генерируемому equals()
     * сравнивать обертки без рефлекшна на каждый вызов: equals — горячий путь
     * HashSet/HashMap движка.
     *
     * @return the wrapped (inner) entity object, or {@code null} when the implementation
     *         does not track it
     */
    default Object getWrappedObject__() {
        return null;
    }

}
