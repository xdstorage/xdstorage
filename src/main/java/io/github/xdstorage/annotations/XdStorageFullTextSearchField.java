/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.xdstorage.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares a field of an entity as a full-text search target.
 *
 * <p>The annotation applies ONLY to fields of type {@code String} or
 * {@code List<String>}/{@code Set<String>}. Declaring on any other type
 * causes a loud registration refusal at class-declare time.
 *
 * <p>The annotation is processed by {@link io.github.xdstorage.search.XdStorageFullTextSearchIndex}
 * at the class-declare path (declare-on-first-save). The engine
 * {@link io.github.xdstorage.IXdFileStorage#searchFullText} uses the declared
 * fields for the BM25-ranked search.
 *
 * @see io.github.xdstorage.search.XdStorageFullTextSearchIndex
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface XdStorageFullTextSearchField {

    /**
     * Whether the field's raw text is stored alongside the postings for the
     * highlight offsets (v1.5 candidate). v1 = always {@code true}.
     */
    boolean store() default true;
}
