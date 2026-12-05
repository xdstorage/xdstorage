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

import io.github.xdstorage.XdStoragePolicy;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares the physical storage policy of the entity class
 * ({@link io.github.xdstorage.XdStoragePolicy}); the default is
 * {@link io.github.xdstorage.XdStoragePolicy#StoreWithParentObject} (embedded — the
 * object is stored inside its parent's record). Classes stored on their own resource
 * declare {@code StoreAsSingleObject} or {@code StoreAsClassObjects}.
 */
@Target(value = ElementType.TYPE)
@Retention(value = RetentionPolicy.RUNTIME)
public @interface XdStorageObjectPolicy {

/** Selects the storage policy.
     * @return where the engine stores the class's objects (default: embedded in the parent) */
    XdStoragePolicy policy() default XdStoragePolicy.StoreWithParentObject;
}
