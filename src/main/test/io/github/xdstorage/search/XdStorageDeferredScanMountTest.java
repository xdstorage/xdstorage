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
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 31 IDXCONC (docs/tasks/2.3.0/31): THE DEFER-SCAN CONTRACT on the read-only mount.
 * The mount holds no writer seat; the index trees sit OUTSIDE the atomic-write
 * family, so the in-place rebuild (the SEARCHREBUILD 62 machinery) would WRITE
 * beside the live writer — the tree-header deletes and the fresh same-id saves hit
 * the folder the writer owns. THE CONTRACT: on the mount, a query that hits the
 * index maintenance need (the torn tree family) answers by the HONEST CLASS SCAN
 * (the same machinery the null-criteria plan serves), with the deferred plan named
 * in the log; the heal belongs to the writer at its next open; the refuse stays
 * only for the broken DATA (the scan then hits it and refuses loudly).
 * TDD: this file ran RED against the pre-implementation tree (the mount performed
 * the physical rebuild writes).
 */
@DisplayName("31 IDXCONC: the mount serves the deferred scan instead of the rebuild writes")
public class XdStorageDeferredScanMountTest {

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "code_idx", indexFieldNames = {"code"}, t = 8)
    public static class DeferDoc {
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

    private Path seedAndTearTree(final Path db, final int volume) throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("defer-seed-"
                + System.nanoTime(), db.toString(), XdStorageConfig.builder().build());
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            for (int n = 0; n < volume; ++n) {
                final DeferDoc doc = new DeferDoc();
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

        // THE TORN SHAPE (the 32 recipe): the search-tree header cut mid-field.
        final Path treeDir = db.resolve("indexes").resolve("XdStorageBTree");
        assertTrue(Files.isDirectory(treeDir), "the tree directory exists");
        Path treeFile = null;
        for (final File candidate : treeDir.toFile().listFiles((dir, name) -> name.endsWith(".yaml"))) {
            if (candidate.getName().contains("code_idx") && !candidate.getName().contains("key_")) {
                treeFile = candidate.toPath();
            }
        }
        assertNotNull(treeFile, "the search-tree header file exists");
        final byte[] original = Files.readAllBytes(treeFile);
        Files.write(treeFile, Arrays.copyOf(original, original.length * 6 / 10));
        return treeFile;
    }

    private static byte[] fileBytes(final Path file) throws Exception {
        return Files.exists(file) ? Files.readAllBytes(file) : null;
    }

    @Test
    @DisplayName("маунт + порванное дерево → запрос отвечает СКАНОМ, index-файлы не тронуты")
    public void mountServesDeferredScanWithoutTouchingIndexFiles() throws Exception {
        final Path db = temp.resolve("db");
        final Path treeFile = seedAndTearTree(db, 30);
        final byte[] tornBytes = fileBytes(treeFile);

        // THE MOUNT (no seat, committed-only): the torn tree must NOT route into the
        // physical rebuild — the query answers by the class scan, the cut files stay cut.
        final IXdFileStorage mount = XdStorageProvider.newOrGetFileStorage("defer-mount-"
                + System.nanoTime(), db.toString(), XdStorageConfig.builder().readOnlyMount(true).build());
        try {
            final IXdStorageTransaction read = mount.beginTransaction(60_000L);
            try {
                final List<String> ids = new ArrayList<String>();
                for (final DeferDoc doc : mount.load(DeferDoc.class, "code_idx", new XdStorageSearchQuery(
                        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "c-7"), null), read)) {
                    ids.add(doc.getId());
                }
                assertEquals(Arrays.asList("id-7"), ids,
                        "the mount answers the indexed query over the torn tree by the deferred scan");
                final IXdStorageTransaction all = mount.beginTransaction(60_000L);
                try {
                    assertEquals(30, mount.count(DeferDoc.class, "code_idx", new XdStorageSearchQuery(), all),
                            "the scan sees the full data volume");
                    mount.rollbackTransaction(all);
                } catch (final Exception allFailure) {
                    mount.rollbackTransaction(all);
                    throw allFailure;
                }
            } catch (final Exception readFailure) {
                mount.rollbackTransaction(read);
                throw readFailure;
            }
        } finally {
            mount.shutdown();
        }
        // THE NO-WRITE PROOF (the heart of the contract): the torn header was NOT
        // replaced — the mount left the index files byte-identical.
        assertEquals(Arrays.toString(tornBytes), Arrays.toString(fileBytes(treeFile)),
                "the mount performed NO rebuild write: the torn header stays torn (the heal belongs to the writer)");
    }

    @Test
    @DisplayName("маунт + порванное дерево + убитые данные → громкий отказ (скан натыкается на разрушенные данные)")
    public void mountRefusesLoudlyWhenTheDataSideIsBroken() throws Exception {
        final Path db = temp.resolve("db");
        final Path treeFile = seedAndTearTree(db, 30);

        // THE DATA SIDE destroyed: the walk-first gate on the writer would refuse —
        // on the mount the SCAN walks the same fragments and must refuse as loudly.
        final Path dataDir = db.resolve("data").resolve("DeferDoc");
        assertTrue(Files.isDirectory(dataDir), "the data class directory exists: " + dataDir);
        final File[] fragments = dataDir.toFile().listFiles((dir, name) -> name.endsWith(".yaml"));
        assertNotNull(fragments);
        assertTrue(fragments.length > 0, "the data fragments exist");
        final byte[] fragOriginal = Files.readAllBytes(fragments[0].toPath());
        Files.write(fragments[0].toPath(), Arrays.copyOf(fragOriginal, Math.max(10, fragOriginal.length / 3)));

        final IXdFileStorage mount = XdStorageProvider.newOrGetFileStorage("defer-mount-broken-"
                + System.nanoTime(), db.toString(), XdStorageConfig.builder().readOnlyMount(true).build());
        try {
            final IXdStorageTransaction read = mount.beginTransaction(60_000L);
            try {
                final XdStorageException refused = assertThrows(XdStorageException.class,
                        () -> mount.load(DeferDoc.class, "code_idx", new XdStorageSearchQuery(
                                new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "c-7"), null), read),
                        "the broken data refuses the deferred scan loudly");
                assertTrue(String.valueOf(refused.getMessage()).toLowerCase().contains("invalid state")
                                || String.valueOf(refused.getMessage()).toLowerCase().contains("cannot")
                                || String.valueOf(refused.getMessage()).toLowerCase().contains("torn"),
                        "the refusal names the state honestly: " + refused.getMessage());
                mount.rollbackTransaction(read);
            } catch (final Exception notRefused) {
                mount.rollbackTransaction(read);
                throw notRefused;
            }
        } finally {
            mount.shutdown();
        }
    }
}
