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

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * IDXTORN 32 (docs/tasks/2.3.0/32): the torn TREE HEADER recovery. The index tree
 * files sit OUTSIDE the atomic-write family — a cut during the checkpoint fold (or
 * any torn write) leaves the header truncated mid-field with no EOF sentinel; the
 * next open's read died with «invalid state of database» (the parse failure was not
 * routed into the 62 torn-family rebuild). THE FIX CONTRACT: the tree-header parse
 * failure routes into the rebuild-from-data (the walk-first gate verifies the data
 * side before the reset — the destroyed data still refuses loudly), the query
 * answers after the in-place heal, the ids and the timestamps untouched. The data
 * were never lost in this shape — the header is derivable from the records.
 * TDD: this file ran RED against the pre-implementation tree (the invalid-state
 * death).
 */
@DisplayName("IDXTORN 32: the torn tree header routes into the rebuild-from-data and serves")
public class XdStorageTornTreeRecoveryTest {

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "code_idx", indexFieldNames = {"code"}, t = 8)
    public static class TornDoc {
        @XdStorageObjectId
        private String id;
        private String code;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getCode() { return code; }
        public void setCode(final String code) { this.code = code; }
    }

    @TempDir
    Path temp;

    @Test
    @DisplayName("оборванный заголовок дерева → rebuild из данных → запрос отвечает; данные целы")
    public void tornTreeHeaderRebuildsFromDataAndServes() throws Exception {
        final Path db = temp.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("torn-tree-"
                + System.nanoTime(), db.toString(), XdStorageConfig.builder().build());
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            for (int n = 0; n < 30; ++n) {
                final TornDoc doc = new TornDoc();
                doc.setId("id-" + n);
                doc.setCode("c-" + n);
                storage.save(doc, tx);
            }
            storage.commitTransaction(tx);
        } catch (final Exception seedFailure) {
            storage.rollbackTransaction(tx);
            throw seedFailure;
        }
        storage.shutdown();

        // THE TORN SHAPE (as filed in 32): the search-tree header cut mid-field, no
        // EOF sentinel. The multi-node volume (t=8, 30 records = 2+ nodes).
        final Path treeDir = db.resolve("indexes").resolve("XdStorageBTree");
        assertTrue(Files.isDirectory(treeDir), "the tree directory exists: " + treeDir);
        Path treeFile = null;
        for (final File candidate : treeDir.toFile().listFiles((dir, name) -> name.endsWith(".yaml"))) {
            if (candidate.getName().contains("code_idx") && !candidate.getName().contains("key_")) {
                treeFile = candidate.toPath();
            }
        }
        assertNotNull(treeFile, "the search-tree header file exists");
        final byte[] original = Files.readAllBytes(treeFile);
        assertTrue(original.length > 40, "the header is substantial: " + original.length);
        Files.write(treeFile, java.util.Arrays.copyOf(original, original.length * 6 / 10));

        // THE SECOND REAL SHAPE (the cross-process kill during the fold): a torn NODE
        // file — the header parses, the node read fails.
        final Path nodeDir = db.resolve("indexes").resolve("XdStorageBTreeNode");
        if (Files.isDirectory(nodeDir)) {
            // a REAL node file only (the "-<N>.yaml" shape): the directory also holds
            // references.yaml — the BTREE CLASS's references resource (the data-side
            // storage); cutting THAT is data destruction, and the walk-first gate
            // refuses it loudly BY DESIGN (the Windows CI caught the blind pick).
            final File[] nodeFiles = nodeDir.toFile().listFiles((dir, name) ->
                    name.matches(".*-\\d+\\.yaml"));
            if (nodeFiles != null && nodeFiles.length > 0) {
                final File nodeFile = nodeFiles[0];
                final byte[] nodeOriginal = Files.readAllBytes(nodeFile.toPath());
                Files.write(nodeFile.toPath(), java.util.Arrays.copyOf(nodeOriginal,
                        nodeOriginal.length * 6 / 10));
            }
        }

        // THE REOPEN + THE QUERY: the torn header must route into the rebuild-from-data
        // (the walk-first gate keeps the destroyed-data loudness), the query answers.
        final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage("torn-tree-re-"
                + System.nanoTime(), db.toString(), XdStorageConfig.builder().build());
        try {
            final IXdStorageTransaction read = reopened.beginTransaction(60_000L);
            try {
                final List<String> ids = new ArrayList<String>();
                for (final TornDoc doc : reopened.load(TornDoc.class, "code_idx", new XdStorageSearchQuery(
                        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "c-7"), null), read)) {
                    ids.add(doc.getId());
                }
                assertEquals(java.util.Collections.singletonList("id-7"), ids,
                        "the torn-tree reopen answers the indexed query (the rebuild served it)");
                reopened.rollbackTransaction(read);
                // THE ROUTING PROOF: the rebuild rewrote the torn header (the cut file
                // is gone — replaced by the fresh same-name tree from the data).
                final byte[] after = Files.readAllBytes(treeFile);
                assertTrue(!java.util.Arrays.equals(after,
                                java.util.Arrays.copyOf(original, original.length * 6 / 10)),
                        "the torn header was replaced by the rebuilt tree (the cut version is gone)");
                assertTrue(Math.abs(after.length - original.length) <= original.length / 20,
                        "the rebuilt tree carries the full original content (the size band, "
                                + after.length + " vs " + original.length + ")");
                final IXdStorageTransaction all = reopened.beginTransaction(60_000L);
                try {
                    assertEquals(30, reopened.count(TornDoc.class, "code_idx", new XdStorageSearchQuery(), all),
                            "the rebuild kept all 30 records — the data side was intact");
                    reopened.rollbackTransaction(all);
                } catch (final Exception allFailure) {
                    reopened.rollbackTransaction(all);
                    throw allFailure;
                }
            } catch (final Exception readFailure) {
                reopened.rollbackTransaction(read);
                throw readFailure;
            }
        } finally {
            reopened.shutdown();
        }
    }
}
