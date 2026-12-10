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
 * The implicit container of the repeated {@link XdStorageObjectSearchIndex}
 * declarations on one entity class (IDXREPT, docs/tasks/2.3.0/23). Never written
 * by hand: javac synthesizes it when {@code @XdStorageObjectSearchIndex} is
 * repeated; the engine reads the instances back through
 * {@code getAnnotationsByType} — {@code XdStorageClassIndexBuilder.buildIndexes}
 * (one {@code XdStorageSearchIndex} per distinct index name) and the MODEL
 * descriptor export.
 *
 * <p>Index names stay unique per class — each repeated declaration carries its
 * own {@code indexName}, the key the queries address.</p>
 */
@Target(value = ElementType.TYPE)
@Retention(value = RetentionPolicy.RUNTIME)
public @interface XdStorageObjectSearchIndexes {

    /** The repeated search-index declarations.
         * @return the declared indexes, in declaration order */
    XdStorageObjectSearchIndex[] value();
}
