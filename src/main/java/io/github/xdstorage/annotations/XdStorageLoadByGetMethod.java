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

package io.github.xdstorage.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a child-collection field for LAZY loading through the generated wrapper's
 * getter: the first getter call loads the collection from the storage
 * ({@code storage.load(getter result, transaction)}) and caches it in the object.
 *
 * <p>Contract notes (docs/GUIDE.md &sect; References between objects):
 * <ul>
 *   <li>the first access must happen inside a transaction — the getter resolves the
 *       field through the thread-bound transaction;</li>
 *   <li>a failed lazy load marks the transaction rollback-only and throws
 *       {@code XdStorageRuntimeException};</li>
 *   <li>the laziness lives in the entity's generated wrapper: with build-time wrappers
 *       (docs/EMBEDDING.md &sect; Running on a JRE) it works on a JRE too; without them
 *       the wrapper is compiled when the class is first used, which takes a JDK.</li>
 * </ul>
 */
@Target(value = ElementType.FIELD)
@Retention(value = RetentionPolicy.RUNTIME)
public @interface XdStorageLoadByGetMethod {

}
