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

package io.github.xdstorage;

import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.fts.XdStorageStringTermsHit;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.structure.update.IXdStorageStructureUpdater;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.utils.XdStorageVersion;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;

/**
 * The file-storage contract: {@link IXdStorage} extended with the capabilities of the
 * on-disk engine — indexed search queries ({@link XdStorageSearchQuery} over
 * {@code @XdStorageObjectSearchIndex} indexes), record-level counts, schema (structure)
 * updates, predicate scans and change watchers.
 *
 * <p>All contract notes of {@link IXdStorage} apply unchanged: the thread-bound
 * transaction requirement (every overload without an explicit transaction argument uses
 * the current thread's binding), no auto-rollback on CRUD failures, MVCC snapshot reads.
 * Open instances through {@link XdStorageProvider}.
 */
public interface IXdFileStorage extends IXdStorage {

    /**
     * A2: the library version (semver, e.g. "2.0.0"), read from the Maven-filtered
     * {@code /xdstorage.properties} resource. "unknown" when the classpath was assembled
     * without Maven filtering.
     *
     * @return the library version string (e.g. "2.1.0"), never {@code null}
     */
    default String getVersion() {
        return XdStorageVersion.getVersion();
    }

    /**
     * Registers a structure updater — a schema-evolution step the engine runs for a class
     * when {@link #executeStructureUpdate(Class)} is invoked. Updaters registered here see
     * the class's stored structure and rewrite it transactionally.
     *
     * @param updater the updater to register
     */
    void registerStructureUpdater(IXdStorageStructureUpdater updater);

    /**
     * Runs the registered structure updaters for the class inside the <b>current
     * transaction</b> (a thread-bound transaction is required) and returns the updaters
     * that were applied. The class must carry an id field.
     *
     * @param cl the entity class whose stored structure to evolve
     * @return the updaters applied, in application order (empty when the structure is current)
     * @throws XdStorageException           when no transaction is bound to the thread, the
     *                                      class has no id field, or an updater fails
     * @throws XdStorageException on a storage-level I/O failure
     */
    List<IXdStorageStructureUpdater> executeStructureUpdate(Class<?> cl) throws XdStorageException;

    /**
     * Loads every object of the class that passes the predicate — an in-snapshot scan
     * (no index required; the predicate runs per materialized record). Requires an open
     * transaction — see {@link #save(Object)}.
     *
     * @param <T>       the entity class
     * @param cl        the entity class
     * @param predicate the filter; a {@code null} predicate is rejected
     * @return the objects visible in the current transaction's snapshot that pass
     * @throws XdStorageException           when no transaction is bound to the thread or
     *                                      the class has no id field
     * @throws XdStorageException on a storage-level I/O failure
     */
    <T> Collection<T> load(Class<T> cl, IXdStoragePredicate<T> predicate) throws XdStorageException;

    /**
     * Loads every object of the class that passes the predicate, inside the given
     * transaction.
     *
     * @param <T>         the entity class
     * @param cl          the entity class
     * @param predicate   the filter; a {@code null} predicate is rejected
     * @param transaction the transaction to read in (must be alive)
     * @return the snapshot-visible objects that pass
     * @throws XdStorageException           when the transaction is not alive or the class
     *                                      has no id field
     * @throws XdStorageException on a storage-level I/O failure
     */
    @SuppressWarnings("unchecked")
    <T> Collection<T> load(Class<T> cl, IXdStoragePredicate<T> predicate, IXdStorageTransaction transaction) throws
            XdStorageException;

    /**
     * Loads objects through a declared search index
     * ({@code @XdStorageObjectSearchIndex}): the query's criteria evaluate against the
     * index records; equality and the FP-1a range operators use the index tree when one
     * applies and degrade to an indexed scan otherwise. The result honors the query's
     * ORDER BY / LIMIT / OFFSET shaping; {@code count(cl, indexName, query)} answers the
     * same matches without materializing them. Requires an open transaction — see
     * {@link #save(Object)}.
     *
     * @param <T>       the entity class
     * @param cl        the entity class
     * @param indexName the {@code indexName} of one of the class's declared search indexes
     * @param query     the query (criteria + shaping); a {@code null} query is rejected
     * @return the matching objects, shaped by the query
     * @throws XdStorageException           when no transaction is bound to the thread, the
     *                                      class/index pair is unknown, or a criterion is
     *                                      malformed (e.g. a non-{@code Comparable} range
     *                                      comparison — mixed types fail loudly)
     * @throws XdStorageException on a storage-level I/O failure
     */
    <T> Collection<T> load(Class<T> cl, String indexName, XdStorageSearchQuery query) throws XdStorageException;

    /**
     * Loads objects through a declared search index inside the given transaction — see
     * {@link #load(Class, String, XdStorageSearchQuery)}.
     *
     * @param <T>         the entity class
     * @param cl          the entity class
     * @param indexName   the {@code indexName} of one of the class's declared search indexes
     * @param query       the query (criteria + shaping)
     * @param transaction the transaction to read in (must be alive)
     * @return the matching objects, shaped by the query
     * @throws XdStorageException           when the transaction is not alive, the
     *                                      class/index pair is unknown, or a criterion is
     *                                      malformed
     * @throws XdStorageException on a storage-level I/O failure
     */
    <T> Collection<T> load(Class<T> cl, String indexName, XdStorageSearchQuery query,
                           IXdStorageTransaction transaction) throws XdStorageException;

    /**
     * Loads objects through a declared search index
     * ({@code @XdStorageObjectSearchIndex}): the query's criteria evaluate against the
     * index records; equality and the FP-1a range operators use the index tree when one
     * applies and degrade to an indexed scan otherwise. The result honors the query's
     * ORDER BY / LIMIT / OFFSET shaping; {@code count(cl, indexName, query)} answers the
     * same matches without materializing them. Requires an open transaction — see
     * {@link #save(Object)}.
     *
     * @param <T>       the entity class
     * @param cl        the entity class
     * @param indexName the {@code indexName} of one of the class's declared search indexes
     * @param searchText the searchable text
     * @return the matching objects, shaped by the query
     * @throws XdStorageException           when no transaction is bound to the thread, the
     *                                      class/index pair is unknown, or a criterion is
     *                                      malformed (e.g. a non-{@code Comparable} range
     *                                      comparison — mixed types fail loudly)
     * @throws XdStorageException on a storage-level I/O failure
     */
    <T> Collection<XdStorageStringTermsHit> find(Class<T> cl, String indexName, String searchText, int limit)
            throws XdStorageException;

    /**
     * Loads objects through a declared full text search index inside the given transaction — see
     * {@link #find(Class, String, String)}.
     *
     * @param <T>         the entity class
     * @param cl          the entity class
     * @param indexName   the {@code indexName} of one of the class's declared search indexes
     * @param searchText  the searchable text
     * @param transaction the transaction to read in (must be alive)
     * @return the matching objects, shaped by the query
     * @throws XdStorageException           when the transaction is not alive, the
     *                                      class/index pair is unknown, or a criterion is
     *                                      malformed
     * @throws XdStorageException on a storage-level I/O failure
     */
    <T> Collection<XdStorageStringTermsHit> find(Class<T> cl, String indexName, String searchText, int limit,
                           IXdStorageTransaction transaction) throws XdStorageException;

    /**
     * Loads objects through a declared search index
     * ({@code @XdStorageObjectSearchIndex}): the query's criteria evaluate against the
     * index records; equality and the FP-1a range operators use the index tree when one
     * applies and degrade to an indexed scan otherwise. The result honors the query's
     * ORDER BY / LIMIT / OFFSET shaping; {@code count(cl, indexName, query)} answers the
     * same matches without materializing them. Requires an open transaction — see
     * {@link #save(Object)}.
     *
     * @param <T>       the entity class
     * @param cl        the entity class
     * @param indexName the {@code indexName} of one of the class's declared search indexes
     * @param searchText the searchable text
     * @return the matching objects, shaped by the query
     * @throws XdStorageException           when no transaction is bound to the thread, the
     *                                      class/index pair is unknown, or a criterion is
     *                                      malformed (e.g. a non-{@code Comparable} range
     *                                      comparison — mixed types fail loudly)
     * @throws XdStorageException on a storage-level I/O failure
     */
    <T> Collection<XdStorageStringTermsHit> find(Class<T> cl, String indexName, String searchText, int limit,
                                              boolean requireAllTerms) throws XdStorageException;

    /**
     * Loads objects through a declared full text search index inside the given transaction — see
     * {@link #find(Class, String, String)}.
     *
     * @param <T>         the entity class
     * @param cl          the entity class
     * @param indexName   the {@code indexName} of one of the class's declared search indexes
     * @param searchText  the searchable text
     * @param transaction the transaction to read in (must be alive)
     * @return the matching objects, shaped by the query
     * @throws XdStorageException           when the transaction is not alive, the
     *                                      class/index pair is unknown, or a criterion is
     *                                      malformed
     * @throws XdStorageException on a storage-level I/O failure
     */
    <T> Collection<XdStorageStringTermsHit> find(Class<T> cl, String indexName, String searchText, int limit,
                                              boolean requireAllTerms, IXdStorageTransaction transaction)
            throws XdStorageException;

    /**
     * 47 FTS (the design §2): the agent-visible full-text state of a class — the
     * annotated field names, BUILT/MISSING (the trie = the incremental index: every
     * write embeds, the reopen restores the graph; STALE = the phase-2 analyzer
     * stamp), the DISTINCT document count of the class. Read-only: no transaction,
     * no side effects (never creates the trie).
     *
     * @param clazz the entity class
     * @return the status (never null)
     * @throws XdStorageException on a storage-level I/O failure or a null class
     */
    io.github.xdstorage.fts.XdStorageFullTextStatus fullTextStatus(Class<?> clazz) throws XdStorageException;

    /**
     * FP-1b (docs/tasks/2.1.0/10): record-level count of the query's snapshot-visible matches,
     * without building the result collection. Ignores the query's ORDER BY / LIMIT / OFFSET
     * (SQL COUNT semantics); runs in the current transaction when one is open.
     *
     * @param cl        the entity class
     * @param indexName the {@code indexName} of one of the class's declared search indexes
     * @param query     the query whose criteria define the matches (shaping is ignored)
     * @return the number of snapshot-visible matches
     * @throws XdStorageException           when no transaction is bound to the thread or
     *                                      the class/index pair is unknown
     * @throws XdStorageException on a storage-level I/O failure
     */
    long count(Class<?> cl, String indexName, XdStorageSearchQuery query) throws XdStorageException;

    /**
     * E11 (docs/tasks/2.3.0/08): rebuilds a DECLARED search index from the records,
     * atomically, in an internal transaction. The index's tree pair is reset and
     * re-inserted from the records through the same machinery the torn-base self-heal
     * uses; on any failure the transaction rolls back and the previous trees stand.
     * The undeclared index name refuses loudly.
     *
     * @param cl        the entity class the index is declared on
     * @param indexName the declared index name
     */
    void rebuildSearchIndex(Class<?> cl, String indexName) throws XdStorageException;

    /**
     * E11 (docs/tasks/2.3.0/08): verifies a DECLARED search index against the records —
     * the read-only parity comparison (no writes). The report holds the records count,
     * the entries count, and the divergences: the records the index does not answer
     * ({@code missing}) and the entries with no record behind them ({@code stale}).
     *
     * @param cl        the entity class the index is declared on
     * @param indexName the declared index name
     * @return the parity report
     */
    IndexVerifyReport verifySearchIndex(Class<?> cl, String indexName) throws XdStorageException;

    /**
     * EXPLAIN (docs/tasks/2.1.0/25): the read-only query plan — which path the engine would
     * take (INDEX_SEEK / INDEX_RANGE_WALK / SCAN), the index, the bound shape, the
     * post-filters, the degradation reason and the shaping summary — WITHOUT executing the
     * query. No records are materialized; no transaction is required (the plan is static:
     * the index metadata is class-level).
     *
     * @param cl        the indexed entity class
     * @param indexName the declared index to explain against
     * @param query     the criteria plus optional shaping
     * @return the query plan value object
     * @throws XdStorageException           when the index does not exist for the class
     * @throws XdStorageException on a storage I/O failure
     */
    io.github.xdstorage.search.query.XdStorageQueryPlan explain(Class<?> cl, String indexName,
                                                                XdStorageSearchQuery query)
            throws XdStorageException;

    /**
     * EXPLAIN: transactional form — the plan is still static, the transaction only guards
     * the index-tree availability probe (an index tree not yet built plans as SCAN).
     *
     * @param cl          the indexed entity class
     * @param indexName   the declared index to explain against
     * @param query       the criteria plus optional shaping
     * @param transaction the caller's transaction
     * @return the query plan value object
     * @throws XdStorageException           when the index does not exist for the class
     * @throws XdStorageException on a storage I/O failure
     */
    io.github.xdstorage.search.query.XdStorageQueryPlan explain(Class<?> cl, String indexName,
                                                                XdStorageSearchQuery query,
                                                                IXdStorageTransaction transaction)
            throws XdStorageException;

    /**
     * FP-1b: transactional form of {@link #count(Class, String, XdStorageSearchQuery)} — the
     * count reflects exactly the given transaction's snapshot.
     *
     * @param cl          the entity class
     * @param indexName   the {@code indexName} of one of the class's declared search indexes
     * @param query       the query whose criteria define the matches (shaping is ignored)
     * @param transaction the transaction whose snapshot to count in
     * @return the number of matches in the transaction's snapshot
     * @throws XdStorageException           when the transaction is not alive or the
     *                                      class/index pair is unknown
     * @throws XdStorageException on a storage-level I/O failure
     */
    long count(Class<?> cl, String indexName, XdStorageSearchQuery query,
               IXdStorageTransaction transaction) throws XdStorageException;

    /**
     * (task 47) The ranked full-text search over the {@code @XdStorageFullTextSearchField}
     * fields of the class. The D-RANK: OR-RANKED default — the candidates = the union
     * (>=1 term), the sort = (1) the DISTINCT matched-term count DESC, (2) BM25 DESC.
     *
     * <p>The hit granularity = (record, field): a record matching in both 'body' and 'title'
     * = TWO entries (the per-field attribution = the owner's shape; the dedupe by id
     * = the caller's choice — the ids repeat adjacently).
     *
     * <p>The record loads through the id-index on demand (the record-by-record philosophy —
     * never the whole record in the answer). The tags = read via the getter
     * (getTags() → List<String>) from the loaded record — the record LOAD happens for
     * the returned hits only (the top-K), never during the ranking.
     *
     * @param clazz the entity class with @XdStorageFullTextSearchField fields
     * @param query the raw text to search (tokenized by the SAME analyzer as save)
     * @param tx the transaction to read in
     * @param limit the top-K limit (default 50)
     * @return the ranked hits (List&lt;XdStorageFullTextHit&gt;) — empty if no FTS for the class
     * @throws XdStorageException when no transaction is bound to the thread, the class has no
     *                            FTS-declared fields, or a storage-level I/O failure occurs
     */
    List<io.github.xdstorage.search.fts.api.XdStorageFullTextHit> searchFullText(
            Class<?> clazz, String query, IXdStorageTransaction tx, int limit) throws XdStorageException;

    /**
     * (task 47) The ranked full-text search with mode=AND (all terms required).
     *
     * @param clazz the entity class
     * @param query the raw text to search
     * @param tx the transaction to read in
     * @param limit the top-K limit
     * @param requireAllTerms if true = the strict AND (the pinned filter before the ranking)
     * @return the ranked hits
     * @throws XdStorageException
     */
    List<io.github.xdstorage.search.fts.api.XdStorageFullTextHit> searchFullText(
            Class<?> clazz, String query, IXdStorageTransaction tx, int limit,
            boolean requireAllTerms) throws XdStorageException;

    /**
     * Feeds every object of the class visible in the current transaction's snapshot to the
     * watcher — a streaming scan without materializing the whole result collection. The
     * watcher runs inside the read; throwing from it fails the scan. Requires an open
     * transaction — see {@link #save(Object)}.
     *
     * @param <T>     the entity class
     * @param cl      the entity class
     * @param watcher the per-object callback; a {@code null} watcher is rejected
     * @throws XdStorageException           when no transaction is bound to the thread or
     *                                      the class has no id field
     * @throws XdStorageException on a storage-level I/O failure
     */
    <T> void watch(Class<T> cl, IXdStorageWatcher<T> watcher) throws XdStorageException;

    /**
     * Feeds every object of the class visible in the given transaction's snapshot to the
     * watcher — see {@link #watch(Class, IXdStorageWatcher)}.
     *
     * @param <T>         the entity class
     * @param cl          the entity class
     * @param watcher     the per-object callback
     * @param transaction the transaction to read in (must be alive)
     * @throws XdStorageException           when the transaction is not alive or the class
     *                                      has no id field
     * @throws XdStorageException on a storage-level I/O failure
     */
    @SuppressWarnings("unchecked")
    <T> void watch(Class<T> cl, IXdStorageWatcher<T> watcher, IXdStorageTransaction transaction) throws
            XdStorageException;

    /**
     * FP-5 (docs/tasks/2.2.0/15): copies this storage's folder to a {@code destination}
     * directory that opens as a storage of its own — under any name, anywhere — and holds
     * what was committed when the copy was taken.
     *
     * <p><b>The copy is self-contained.</b> Since PORTREL (2.2.0) the recorded resource
     * ids are storage-relative and resolve wherever the copy stands, so even a folder
     * copied by hand (closed) opens as itself. {@code backupTo} additionally rewrites the
     * recorded prefixes inside a folder written by an earlier version, so its legacy
     * values do not name the original: the copy answers the same queries whether or not
     * the original still exists. It passes {@link XdStorageProvider#verify(java.nio.file.Path)}.
     *
     * <p><b>The contract is a quiesced copy.</b> The call shuts this storage down — its
     * shutdown checkpoint moves every committed change into the base files — and then
     * copies the folder (without the lock file). Nothing can be committed through this
     * instance afterwards: open the folder again with
     * {@link XdStorageProvider#newOrGetFileStorage(String, String, int)} to keep working.
     * A commit that was in flight when the copy was taken is cut the way a crash cuts it;
     * its journal replays when either folder is next opened.
     *
     * <p>{@code destination} must be a new or an empty directory outside the storage folder.
     * When the copy fails, a destination the call created is removed again.
     *
     * <p>Out of scope: incremental or scheduled backups, compression, encryption; the CLI
     * wrapper is task 16.
     *
     * @param destination where the copy goes — new or empty
     * @throws XdStorageException when the folder cannot be copied
     * @throws XdStorageException           when the storage is already shut down
     */
    void backupTo(Path destination) throws XdStorageException;
}
