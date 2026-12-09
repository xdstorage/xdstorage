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

package io.github.xdstorage.exceptions;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.IXdStoragePredicate;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.docs.ChildJoinBoard;
import io.github.xdstorage.docs.ChildJoinIssue;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * EXSURF 78 (docs/tasks/2.2.0/78): the exception-surface CONTRACT pins. The
 * maintainer's spec, not a description of today's behavior:
 * <ol>
 *   <li>the storage operations (save/update/load/delete + the read family) throw
 *   ONLY the checked {@link XdStorageException};</li>
 *   <li>commit/rollback throw ONLY the unchecked {@link XdStorageRuntimeException}
 *   (the SHUTCKPT refusal family already matches — documented, not changed);</li>
 *   <li>every collection-returning load/find returns an EMPTY collection — never
 *   null;</li>
 *   <li>after ANY failed operation inside a transaction the transaction stays
 *   rollback-able — the consumer's catch → rollback flow works end-to-end.</li>
 * </ol>
 * The signature checks iterate {@code getDeclaredMethods()} without assuming any
 * order (the JVM makes no ordering promise — the method order is NEVER pinned).
 * The type-tree pins lock the bucket hierarchy mechanically: the named engine
 * exception types reachable through operations are subtypes of the checked root.
 */
@DisplayName("EXSURF 78: контракт поверхности исключений — сигнатуры, корзины, пустые коллекции, catch→rollback")
public class XdStorageExceptionSurfaceContractTest {

    /** The unchecked-bucket methods (the contract line 2): NO checked declarations. */
    private static final List<String> UNCHECKED_BUCKET = Arrays.asList("commitTransaction", "rollbackTransaction");

    /** The lifecycle/no-throw methods excluded from the checked-bucket signature scan. */
    private static final List<String> LIFECYCLE_OR_NO_THROW = Arrays.asList("shutdown", "close", "getName",
            "getVersion", "getMetrics", "getTransactionManager", "getConfig", "getFolder");

    @TempDir
    Path folder;

    // ==== (a) the signature pins ====

    @Test
    @DisplayName("сигнатуры: каждая операция интерфейса объявляет ТОЛЬКО XdStorageException (checked-корзина)")
    public void signatures_OperationsDeclareOnlyXdStorageException() {
        final List<String> violations = new ArrayList<>();
        for (final Method method : IXdFileStorage.class.getDeclaredMethods()) {
            if (UNCHECKED_BUCKET.contains(method.getName()) || LIFECYCLE_OR_NO_THROW.contains(method.getName())
                    || method.getName().startsWith("beginTransaction")) {
                continue;
            }
            for (final Class<?> declared : method.getExceptionTypes()) {
                if (!declared.equals(XdStorageException.class)) {
                    violations.add(method.getName() + " declares " + declared.getName());
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "the operations must declare ONLY XdStorageException (checked); violations: " + violations);
    }

    @Test
    @DisplayName("сигнатуры: commit и rollback НЕ объявляют checked-исключений (unchecked-корзина)")
    public void signatures_CommitAndRollbackDeclareNoCheckedExceptions() {
        final List<String> violations = new ArrayList<>();
        for (final Method method : IXdFileStorage.class.getDeclaredMethods()) {
            if (!UNCHECKED_BUCKET.contains(method.getName())) {
                continue;
            }
            for (final Class<?> declared : method.getExceptionTypes()) {
                violations.add(method.getName() + " declares checked " + declared.getName());
            }
        }
        assertTrue(violations.isEmpty(), "commit/rollback must declare no checked exceptions; violations: "
                + violations);
    }

    // ==== the type-tree pins (the bucket hierarchy, mechanical) ====

    @Test
    @DisplayName("тип-дерево: именованные типы, достижимые через операции, — под checked-корнем")
    public void typeTree_OperationReachableNamedTypes_AreCheckedBucketSubtypes() {
        assertTrue(XdStorageException.class.isAssignableFrom(XdStorageTrustBoundaryException.class),
                "the trust refusal is an operation refusal — the checked bucket");
        assertTrue(XdStorageException.class.isAssignableFrom(XdStorageWrapperGenerationException.class),
                "the runtime codegen failure rides the FIRST save — the checked bucket");
        assertTrue(XdStorageException.class.isAssignableFrom(XdStorageReferenceInvisibleException.class),
                "the invisible-reference family is already under the root");
    }

    // ==== the CONNEXIT guard (task 2.3.0/18): the server-era fossil stays unthrown ====

    @Test
    @DisplayName("ни одна операция движка больше не объявляет и не бросает ConnectionException")
    public void connexit_NoOperationDeclaresOrThrowsTheConnectionException() throws Exception {
        final List<String> violations = new ArrayList<>();
        for (final Class<?> contract : new Class<?>[] {io.github.xdstorage.IXdStorage.class, IXdFileStorage.class}) {
            for (final Method method : contract.getDeclaredMethods()) {
                for (final Class<?> declared : method.getExceptionTypes()) {
                    if (declared.getName().equals(
                            "io.github.xdstorage.exceptions.XdStorageConnectionException")) {
                        violations.add(contract.getSimpleName() + "." + method.getName());
                    }
                }
            }
        }
        final java.util.List<String> throwing = new ArrayList<>();
        final java.nio.file.Path root = java.nio.file.Paths.get("src/main/java");
        try (final java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files.walk(root)) {
            walk.filter(p -> p.toString().endsWith(".java")).forEach(p -> {
                try {
                    for (final String line : java.nio.file.Files.readAllLines(p)) {
                        if (line.contains("throw new XdStorageConnectionException")) {
                            throwing.add(p.toString());
                        }
                    }
                } catch (final java.io.IOException ignored) {
                }
            });
        }
        assertTrue(violations.isEmpty(),
                "the facade must not declare the connection exception; violations: " + violations);
        assertTrue(throwing.isEmpty(),
                "nothing in main may throw the deprecated connection exception; sites: " + throwing);
    }

    // ==== (b) the behavioral probes per failure family ====

    @Test
    @DisplayName("закрытое хранилище + save = checked-корзина (сегодня: unchecked из ensureOpen)")
    public void behavior_SaveOnClosedStorage_IsTheCheckedBucket() throws Exception {
        final IXdFileStorage storage = open("closed-save");
        final ExSurfEntity e = entity("closed-1", 1L);
        storage.shutdown();

        assertThrows(XdStorageException.class, () -> storage.save(e),
                "the closed-storage operation refusal is an operation failure — the checked bucket");
    }

    @Test
    @DisplayName("закрытое хранилище + commit = unchecked-корзина (SHUTCKPT-тип совпадает — задокументировано)")
    public void behavior_CommitOnClosedStorage_IsTheUncheckedBucket() throws Exception {
        final IXdFileStorage storage = open("closed-commit");
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        storage.shutdown();

        assertThrows(XdStorageRuntimeException.class, () -> storage.commitTransaction(tx),
                "the closed-storage commit refusal = the unchecked bucket (SHUTCKPT-51, documented)");
    }

    @Test
    @DisplayName("null-транзакция через save = checked-корзина (не raw NPE/IAE из глубины)")
    public void behavior_NullTransactionThroughSave_IsTheCheckedBucket() throws Exception {
        final IXdFileStorage storage = open("null-tx");
        final ExSurfEntity e = entity("ntx-1", 1L);
        try {
            assertThrows(XdStorageException.class, () -> storage.save(e, null),
                    "a null transaction through an operation = the checked bucket");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("null-объект через save = checked-корзина (сегодняшняя ячейка :301 — уже зелёная, пин)")
    public void behavior_NullObjectThroughSave_IsTheCheckedBucket() throws Exception {
        final IXdFileStorage storage = open("null-obj");
        try {
            assertThrows(XdStorageException.class, () -> storage.save(null),
                    "a null object through an operation = the checked bucket");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("FK-veto на коммите = unchecked-корзина (ChildJoinBoard/Issue: удаление ребёнка с живой ссылкой)")
    public void behavior_FkVetoAtCommit_IsTheUncheckedBucket() throws Exception {
        final IXdFileStorage storage = open("fk-veto");
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final ChildJoinBoard board = new ChildJoinBoard();
        board.setId(1L);
        board.setName("exsurf-veto-board");
        final ChildJoinIssue issue = new ChildJoinIssue();
        issue.setId(100L);
        issue.setLabel("exsurf-veto-label");
        board.getIssues().add(issue);
        storage.save(board, tx);
        storage.commitTransaction(tx);

        final IXdStorageTransaction dtx = storage.beginTransaction(60_000L);
        final ChildJoinIssue loaded = storage.load(ChildJoinIssue.class, 100L, dtx);
        storage.delete(loaded, dtx);
        assertThrows(XdStorageRuntimeException.class, () -> storage.commitTransaction(dtx),
                "the FK veto fires at commit — the unchecked bucket");
        dtx.rollback();
        storage.shutdown();
    }

    // ==== (c) the empty-collection pins ====

    @Test
    @DisplayName("коллекции на пустом хранилище: пусто = ПУСТАЯ коллекция, никогда null")
    public void collections_EmptyStorage_AllCollectionsEmptyNeverNull() throws Exception {
        final IXdFileStorage storage = open("empty");
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Collection<ExSurfEntity> all = storage.load(ExSurfEntity.class, tx);
            assertNotNull(all, "load(Class, tx) never returns null");
            assertEquals(0, all.size(), "the empty storage serves an empty collection");

            final Collection<ExSurfEntity> filtered = storage.load(ExSurfEntity.class,
                    (IXdStoragePredicate<ExSurfEntity>) object -> false, tx);
            assertNotNull(filtered, "load(Class, predicate, tx) never returns null");
            assertEquals(0, filtered.size(), "the filtered load on the empty storage = empty");

            final Collection<ExSurfEntity> searched = storage.load(ExSurfEntity.class, "exsurf_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, "nothing-matches"), null), tx);
            assertNotNull(searched, "the search load never returns null");
            assertEquals(0, searched.size(), "the non-matching search load = empty");
            tx.rollback();
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("коллекции на нес совпавшем запросе по данным: пусто = ПУСТАЯ коллекция, не null")
    public void collections_NonMatchingQuery_EmptyNeverNull() throws Exception {
        final IXdFileStorage storage = open("nomatch");
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(entity("nm-1", 1L), tx);
            storage.commitTransaction(tx);

            final IXdStorageTransaction qtx = storage.beginTransaction(60_000L);
            final Collection<ExSurfEntity> misses = storage.load(ExSurfEntity.class,
                    (IXdStoragePredicate<ExSurfEntity>) object -> false, qtx);
            assertNotNull(misses, "the non-matching predicate load never returns null");
            assertEquals(0, misses.size(), "the non-matching predicate load = empty");
            qtx.rollback();
        } finally {
            storage.shutdown();
        }
    }

    // ==== (d) the rollback-flow pin ====

    @Test
    @DisplayName("catch→rollback: упавшая операция внутри tx не ломает rollback; хранилище живо, состояние до tx")
    public void rollbackFlow_FailedOperationInsideTx_ThenRollbackClean() throws Exception {
        final IXdFileStorage storage = open("rbflow");
        try {
            // the failed operation INSIDE a transaction: a null object after begin
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(entity("ok-1", 1L), tx);
            try {
                storage.save(null, tx);
                throw new AssertionError("the null-object save must refuse");
            } catch (final XdStorageException expected) {
                // THE CONTRACT FLOW: catch → rollback works by contract
                tx.rollback();
            }

            // the storage is open and serves; the rolled-back tx's writes are invisible
            final IXdStorageTransaction check = storage.beginTransaction(60_000L);
            final Collection<ExSurfEntity> after = storage.load(ExSurfEntity.class, check);
            assertNotNull(after, "the storage serves after the catch → rollback flow");
            assertEquals(0, after.size(), "the rolled-back transaction's writes are invisible");
            check.rollback();

            // the storage keeps serving a fresh transaction
            final IXdStorageTransaction next = storage.beginTransaction(60_000L);
            storage.save(entity("next-1", 2L), next);
            storage.commitTransaction(next);
            final IXdStorageTransaction verifyTx = storage.beginTransaction(60_000L);
            assertEquals(1, storage.load(ExSurfEntity.class, verifyTx).size(),
                    "the storage serves after the catch → rollback flow");
            verifyTx.rollback();
        } finally {
            storage.shutdown();
        }
    }

    // ==== the helpers ====

    private IXdFileStorage open(final String tag) {
        return XdStorageProvider.newOrGetFileStorage("exsurf-" + tag + "-" + System.nanoTime(),
                folder.resolve(tag).toString(), 64, FilesFormat.YAML);
    }

    private ExSurfEntity entity(final String id, final long score) {
        final ExSurfEntity e = new ExSurfEntity();
        e.setId(id);
        e.setScore(score);
        return e;
    }

    /** The contract probe entity: the simplest ClassObjects shape with an id and one indexed field. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @io.github.xdstorage.annotations.XdStorageObjectSearchIndex(indexName = "exsurf_idx",
            indexFieldNames = {"score"}, t = 8)
    public static class ExSurfEntity {
        @XdStorageObjectId
        private String id;
        private Long score;

        public String getId() {
            return id;
        }

        public void setId(final String id) {
            this.id = id;
        }

        public Long getScore() {
            return score;
        }

        public void setScore(final Long score) {
            this.score = score;
        }
    }
}
