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

package io.github.xdstorage.search;

import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.XdStorageTransaction;

import java.util.Collection;

/**
 * The query-executor contract of the secondary search indexes: index maintenance on
 * insert/update/delete of indexed entities, and query execution that selects the access
 * plan per criterion — an ordered B+tree walk for the range family (GT/GTE/LT/LTE/
 * BETWEEN/IN), an exact key lookup for EQUALS, a whole-index scan otherwise — with
 * FP-1b ORDER BY / LIMIT / OFFSET shaping pushed down where the plan allows it.
 * Results are snapshot-consistent: every returned object is re-read through the
 * caller's transaction.
 *
 * <p>Engine-internal — not part of the public API. Implementations are reached through
 * the engine's services locator inside a caller's transaction; calls are as thread-safe
 * as the underlying storage and resource locking.</p>
 */
public interface IXdStorageSearchManager {

    /**
     * E11 (docs/tasks/2.3.0/08): the public rebuild — the declared index's tree pair
     * reset and rebuilt from the records atomically (the 62 machinery).
     *
     * @param cl        the entity class the index is declared on
     * @param indexName the declared index name
     * @throws io.github.xdstorage.exceptions.XdStorageException when the index is
     *         undeclared or the rebuild fails (the transaction rolls back)
     */
    void rebuildIndexFromRecords(Class<?> cl, String indexName) throws XdStorageException;

    /**
     * E11 (docs/tasks/2.3.0/08): the public verify — the read-only records-vs-entries
     * parity report.
     *
     * @param cl        the entity class the index is declared on
     * @param indexName the declared index name
     * @return the parity report
     * @throws io.github.xdstorage.exceptions.XdStorageException when the index is
     *         undeclared or the verification fails
     */
    io.github.xdstorage.IndexVerifyReport verifyIndexAgainstRecords(Class<?> cl, String indexName)
            throws XdStorageException;

    /**
     * Whether the object's class declares at least one search index.
     *
     * @param object the object to inspect (its class is the authority)
     * @return {@code true} when the class has at least one declared index
     */
    boolean hasIndex(Object object);

    /**
     * Indexes one object into every search index declared on its class, inside the
     * caller's transaction. A {@code null} object is ignored.
     *
     * @param object      the object to index
     * @param transaction the caller's transaction
     * @throws XdStorageException           on an indexing or storage failure
     * @throws XdStorageException on a storage I/O failure (a retry may help)
    

              the connection-level failure (I/O, the lock, the descriptor) — the retry may help
     */
    void insert(Object object, XdStorageTransaction transaction) throws XdStorageException;

    /**
     * Indexes a collection of objects of one entity class, skipping already-indexed
     * members (a non-null id marks them as indexed). Null members are ignored.
     *
     * @param objects     the objects to index (non-empty, one entity class)
     * @param transaction the caller's transaction
     * @throws XdStorageException           on an indexing or storage failure
     * @throws XdStorageException on a storage I/O failure (a retry may help)
    

              the connection-level failure (I/O, the lock, the descriptor) — the retry may help
     */
    void insert(Collection<?> objects, XdStorageTransaction transaction) throws XdStorageException;

    /**
     * APPASKS A-6: the one-shot index build for a DEFERRED batch — the records are
     * already data-persisted in the caller's transaction (the ids assigned); the
     * unique pre-checks run first (the in-batch duplicates + the committed holders
     * veto the whole batch), then the per-index resource locks hoist out of the
     * loop and the batch's index records land in one pass.
     *
     * @param objects     the batch (the same class as the declared indexes)
     * @param transaction the caller's transaction
     * @throws XdStorageException naming the unique index and the holder on a conflict
     */
    void insertDeferredBatch(Collection<?> objects, XdStorageTransaction transaction) throws XdStorageException;

    /**
     * Re-indexes one object after a change, inside the caller's transaction. The object
     * must already be indexed.
     *
     * @param object      the changed object to re-index
     * @param transaction the caller's transaction
     * @throws XdStorageException           when the object is not indexed, or on a storage failure
     * @throws XdStorageException on a storage I/O failure (a retry may help)
    

              the connection-level failure (I/O, the lock, the descriptor) — the retry may help
     */
    void update(Object object, XdStorageTransaction transaction) throws XdStorageException;

    /**
     * Removes one object from every search index declared on its class, inside the
     * caller's transaction.
     *
     * @param reference   the object to de-index
     * @param transaction the caller's transaction
     * @throws XdStorageException           on a de-indexing or storage failure
     * @throws XdStorageException on a storage I/O failure (a retry may help)
    

              the connection-level failure (I/O, the lock, the descriptor) — the retry may help
     */
    void delete(Object reference, XdStorageTransaction transaction) throws XdStorageException;

    /**
     * Removes a collection of objects of one entity class from every search index
     * declared on the class, inside the caller's transaction.
     *
     * @param references  the objects to de-index (non-empty, one entity class)
     * @param transaction the caller's transaction
     * @throws XdStorageException           on a de-indexing or storage failure
     * @throws XdStorageException on a storage I/O failure (a retry may help)
    

              the connection-level failure (I/O, the lock, the descriptor) — the retry may help
     */
    void delete(Collection<?> references, XdStorageTransaction transaction) throws XdStorageException;

    /**
     * Executes the query against the named index of the entity class, inside the caller's
     * transaction: the criteria select the access plan (ordered tree walk / key lookup /
     * scan) and the objects behind the matched records are fetched snapshot-visible. An
     * unknown index name fails loudly.
     *
     * @param <T>         the entity type
     * @param cl          the indexed entity class
     * @param indexName   the declared index to query
     * @param query       the criteria plus optional ORDER BY / LIMIT / OFFSET shaping
     * @param transaction the caller's transaction (defines the snapshot)
     * @return the matching objects (empty when nothing matches or the index is empty);
     *         ordered only when the query requests ORDER BY
     * @throws XdStorageException           when the index does not exist for the class, or on a storage failure
     * @throws XdStorageException on a storage I/O failure (a retry may help)
     */
    <T> Collection<T> search(Class<T> cl, String indexName, XdStorageSearchQuery query,
                             XdStorageTransaction transaction) throws XdStorageException;

    /**
     * FP-1b (docs/tasks/2.1.0/10): record-level count of the query's snapshot-visible matches.
     * Ignores the query's ORDER BY / LIMIT / OFFSET shaping (SQL COUNT semantics). Every counted
     * record passes the same snapshot-visibility read as a load(), so the number is exactly the
     * size the equivalent search() would return; the objects are read but not retained.
     *
     * @param cl          the indexed entity class
     * @param indexName   the declared index to count against
     * @param query       the criteria (ORDER BY / LIMIT / OFFSET shaping is ignored)
     * @param transaction the caller's transaction (defines the snapshot)
     * @return the number of snapshot-visible records satisfying the query's criteria
     * @throws XdStorageException           when the index does not exist for the class, or on a storage failure
     * @throws XdStorageException on a storage I/O failure (a retry may help)
     */
    long count(Class<?> cl, String indexName, XdStorageSearchQuery query,
               XdStorageTransaction transaction) throws XdStorageException;

    /**
     * EXPLAIN (docs/tasks/2.1.0/25): the read-only query plan — the path the engine would
     * take (seek / ordered range walk / scan), the bound shape, the post-filters, the
     * degradation reason — WITHOUT executing the query. Built from the same classification
     * the execution lives by (handleQuery), so the plan cannot disagree with it. No records
     * are materialized; the plan is static (index metadata is class-level), the transaction
     * only guards the index-tree availability probe.
     *
     * @param cl          the indexed entity class
     * @param indexName   the declared index to explain against
     * @param query       the criteria plus optional shaping
     * @param transaction the caller's transaction ({@code null} — an internal probe)
     * @return the query plan value object
     * @throws XdStorageException          when the index does not exist for the class
     * @throws XdStorageException on a connection-level failure
     */
    io.github.xdstorage.search.query.XdStorageQueryPlan explain(Class<?> cl, String indexName,
                                                                XdStorageSearchQuery query,
                                                                XdStorageTransaction transaction)
            throws XdStorageException;
}
