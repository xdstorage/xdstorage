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
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares a named search index over the entity's fields — the surface queried by
 * {@code IXdFileStorage.load(cl, indexName, query)} and {@code count(...)}.
 *
 * <p><b>Repeatable</b>: one class may declare several search indexes (IDXREPT,
 * docs/tasks/2.3.0/23) — an independent primary key per query shape; each
 * declaration names its own {@code indexName()}. The builder has always iterated
 * the repeated instances ({@code getAnnotationsByType}); this meta-annotation is
 * what makes the declaration side legal.
 *
 * <p>The FIRST declared index field is the index's PRIMARY value: it becomes the
 * B+tree key that {@code XdStoragePrimaryCriterion} compares against and the value
 * ORDER BY sorts on; the remaining fields are stored alongside each record and answer
 * the secondary criteria. {@code t()} tunes both per-index trees' fill factor;
 * {@code childrenIndexes()} joins child-class indexes into the query plan (see
 * {@link XdStorageObjectChildSearchIndex}).
 */
@Repeatable(XdStorageObjectSearchIndexes.class)
@Target(value = ElementType.TYPE)
@Retention(value = RetentionPolicy.RUNTIME)
public @interface XdStorageObjectSearchIndex {

/** Names the index.
      * @return the index's name — the {@code indexName} argument of {@code load(cl, indexName, query)}. Unique per
      * class. */
    String indexName();

/** Lists the indexed fields.
     * @return the indexed fields; the FIRST one is the PRIMARY value (the tree key ORDER BY sorts on) */
    String[] indexFieldNames();

    /**
     * B+Tree fill factor for the two per-index trees (main value tree + key tree).
     * Default 64 — the measured optimum of the config sweep (docs/history/PERFORMANCE-RECOMMENDATIONS.md §7):
     * best indexed-insert throughput and cold-search latency. The pre-study default 500 is ~5×
     * slower on indexed inserts and pays tens of ms on the first cold query.
     *
     * @return the B+tree minimum degree (fill factor) for both per-index trees
     */
    int t() default 64;

/** Lists the joined child indexes.
     * @return child-class indexes joined into this index's query plan (empty = no joins) */
    XdStorageObjectChildSearchIndex[] childrenIndexes() default {};

/**
     * APPASKS A-4 (docs/tasks/2.3.0/12): the UNIQUE flag over the index's FIRST field
     * (the seek key). When {@code true}, the write side vetoes the duplicate: the save
     * of a record whose key already sits in the index refuses with the named
     * exception («the unique index &lt;name&gt; already holds &lt;value&gt; (record
     * &lt;id&gt;)» — the checked CRUD bucket), the same-record update is exempt (the
     * own id), the delete frees the key. The {@code null} key is not indexed — the
     * multiple nulls are allowed (the SQL-standard semantics). The staged seek inside
     * the same transaction makes the same-tx duplicate refuse too (the
     * read-your-own-writes seek); the index resource's write lock serializes the
     * parallel savers, so the post-commit holder is visible to the next save's seek.
     *
     * @return {@code true} when the index's primary key must stay unique
     */
    boolean unique() default false;
}
