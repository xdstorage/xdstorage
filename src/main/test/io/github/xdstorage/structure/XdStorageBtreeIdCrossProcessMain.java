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

package io.github.xdstorage.structure;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.btree.XdStorageBTree;
import io.github.xdstorage.btree.XdStorageBTreeId;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;

import java.util.Arrays;

/**
 * BTREEID (docs/tasks/2.3.0/03): the CROSS-PROCESS probe's reader — a fresh JVM opens
 * a folder written by another process and serves the search index through the
 * classloader-safe {@code XdStorageBTreeId} identity. Run by
 * {@code XdStorageSearchReindexEndToEndTest.crossProcessReopenServesThroughFreshJvm};
 * not a JUnit test (the name never matches the surefire includes).
 *
 * <p>The contract checked here, in a JVM that has never seen the writer's process:
 * the stored tree identities (persisted as the class-name strings) resolve against
 * THIS JVM's own entity Class; the finds serve the pre-existing records; a write
 * cycle through this JVM's own identity lands and is visible to a fresh read.</p>
 *
 * <p>Exit codes: 0 = the whole flow served; 1 = any check failed (the reason on
 * stdout, prefixed {@code [CP]}).</p>
 */
public final class XdStorageBtreeIdCrossProcessMain {

    private XdStorageBtreeIdCrossProcessMain() {
    }

    /**
     * Runs the reader flow.
     *
     * @param args args[0] = the storage folder written by the writer process
     */
    public static void main(final String[] args) {
        try {
            if (args.length < 1) {
                System.out.println("[CP] FAIL the folder argument is required");
                System.exit(1);
            }
            final String folder = args[0];
            final Class<?> entity = Class.forName(args[1]);

            final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                    "btreeid-cp-reader-" + System.nanoTime(), folder, 64,
                    io.github.xdstorage.serialization.FilesFormat.YAML);
            try {
                final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
                final long equals200 = storage.count(entity, "reindex_idx", new XdStorageSearchQuery(
                        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, 200L), null), tx);
                check(equals200 == 1, "count(EQUALS 200L)=" + equals200 + " (expected 1)");
                final long gte100 = storage.count(entity, "reindex_idx", new XdStorageSearchQuery(
                        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.GTE, 100L), null), tx);
                check(gte100 == 3, "count(GTE 100L)=" + gte100 + " (expected 3)");
                @SuppressWarnings({"unchecked", "rawtypes"})
                final java.util.Collection<?> all = storage.load((Class) entity,
                        (io.github.xdstorage.IXdStoragePredicate) o -> true, tx);
                check(all != null && all.size() == 3, "load-all=" + (all == null ? "NULL" : all.size()));

                // the BTREEID core: the tree identity lookup in a JVM that has never seen
                // the writer — the stored identities restore against THIS JVM's Class and
                // the name-based compare matches the live query identity
                final XdStorageBTree tree = storage.load(XdStorageBTree.class,
                        new XdStorageBTreeId(entity, "reindex_idx"), tx);
                check(tree != null, "the search tree load answered null");
                final int[] seen = {0};
                tree.read(storage, tx, new io.github.xdstorage.btree.IXdStorageBTreeViewer() {
                    @Override
                    public void look(final Comparable key, final Object rec) {
                        seen[0]++;
                    }
                });
                check(seen[0] == 3, "the tree walk saw " + seen[0] + " entries (expected 3)");

                // the write cycle through THIS JVM's identity: lands and is visible
                final Object fresh = entity.getDeclaredConstructor().newInstance();
                entity.getMethod("setId", String.class).invoke(fresh, "cp-400");
                entity.getMethod("setScore", Long.class).invoke(fresh, 400L);
                storage.save(fresh, tx);
                storage.commitTransaction(tx);

                final IXdStorageTransaction verify = storage.beginTransaction(60_000L);
                final long after = storage.count(entity, "reindex_idx", new XdStorageSearchQuery(
                        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, 400L), null), verify);
                check(after == 1, "the fresh write's count(EQUALS 400L)=" + after + " (expected 1)");
                verify.rollback();
            } finally {
                storage.shutdown();
            }
            System.out.println("[CP] OK the cross-process reopen served: " + Arrays.asList(args));
            System.exit(0);
        } catch (final Throwable failure) {
            System.out.println("[CP] FAIL " + failure);
            failure.printStackTrace(System.out);
            System.exit(1);
        }
    }

    private static void check(final boolean condition, final String what) {
        if (!condition) {
            throw new IllegalStateException("the cross-process check failed: " + what);
        }
    }
}
