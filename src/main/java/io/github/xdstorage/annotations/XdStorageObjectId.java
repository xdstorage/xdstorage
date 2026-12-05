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
 * Marks the entity's primary-key field — every stored class MUST carry exactly one.
 * The field needs a getter and a setter, and its type must be constructible from a
 * {@link String} (a constructor taking one {@code String} argument) unless it is a
 * simple type ({@code String}, {@code Long}/{@code long}, {@code Integer}/{@code int},
 * {@code UUID}).
 *
 * <p>Who assigns the id is chosen on the same field via
 * {@link XdStorageObjectFieldProperties}: with the default
 * {@code DATABASE_GENERATOR} a {@code null} id is generated inside the
 * {@code save} call and written back onto the same instance.
 */
@Target(value = ElementType.FIELD)
@Retention(value = RetentionPolicy.RUNTIME)
public @interface XdStorageObjectId {

}
