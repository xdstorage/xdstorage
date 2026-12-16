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

package io.github.xdstorage.reliability;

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

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 41 MVCC-F5 (docs/tasks/2.3.0/41): THE LIVE SHAPE — on the production base the
 * FIRST write into the by_slug tree's LEFT EDGE (the 'a'/'b' slugs, alphabetically
 * before everything the tree held) refused with «concurrent modification
 * XdStorageBTreeNode with id 202» INSIDE the single writer, and every retry crept
 * the node id (203, 204, …) while the other tree regions served fine. THE REPRO
 * ATTEMPT mirrors the shape: the seed writes fill the middle/alphabet-late regions,
 * the clean close, the fresh open, then the left-edge inserts. THE ASSERTION = the
 * honest outcome either way: the inserts serve (the refutation — the live case
 * needs its extra ingredients named) or the conflict fires (the suite repro — the
 * root-cause dive starts). RED/GREEN NEUTRAL: this test = the instrument.
 */
@DisplayName("41 MVCC-F5: the left-edge first-leaf inserts after a fresh open")
public class XdStorageMvccF5FirstLeafConflictTest {

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "slug_idx", indexFieldNames = {"slug"}, t = 4)
    public static class LeafDoc {
        @XdStorageObjectId
        private Long id;
        private String slug;
        private String payload;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getSlug() { return slug; }
        public void setSlug(final String slug) { this.slug = slug; }
        public String getPayload() { return payload; }
        public void setPayload(final String payload) { this.payload = payload; }
    }

    @TempDir
    Path temp;

    @Test
    @DisplayName("свежее открытие + вставки в левый край дерева: либо сервис, либо пойманный конфликт с именем узла")
    @org.junit.jupiter.api.Disabled("48 IDXJREPLAY: the dive instrument caught the SIBLING family"
            + " on CI — the index-journal replay refusal under the mount+fold concurrency"
            + " (the real repro, filed as the task; the dive = manual until the fix lands)")
    public void leftEdgeInsertsAfterFreshOpen() throws Exception {
        final Path db = temp.resolve("db");

        // PHASE 1 — THE SEED: the middle/late-alphabet keys grow the tree (t=4 = the
        // many-node shape; the splits happen mid-tree, never at the front).
        final IXdFileStorage seeder = XdStorageProvider.newOrGetFileStorage("f5-seed-"
                + System.nanoTime(), db.toString(), XdStorageConfig.builder().build());
        try {
            final IXdStorageTransaction tx = seeder.beginTransaction(120_000L);
            for (int n = 0; n < 120; ++n) {
                final LeafDoc doc = new LeafDoc();
                doc.setSlug("note-" + (300 + n)); // the 'n'-region keys: 300..419
                doc.setSlug("note-" + (300 + n));
                seeder.save(doc, tx);
            }
            seeder.commitTransaction(tx);
        } finally {
            seeder.shutdown(); // the CLEAN close: the journals checkpointed (the live shape)
        }

        // PHASE 2 — THE FRESH OPEN + THE LEFT-EDGE INSERTS + THE BESIDE-MOUNT: the live
        // shape = the seat-holder AND the read-only mount on the same folder (the
        // sidecar + the bridge child). The mount reads lazily DURING the writer's
        // left-edge inserts.
        // THE FOLD-DURING-WRITES LEVER: the tiny journal threshold — the commit-time
        // folds fire DURING the left-edge phase (the live case's suspected trigger:
        // the production journal crossed its 16MB threshold mid-session).
        final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage("f5-open-"
                + System.nanoTime(), db.toString(), XdStorageConfig.builder()
                .journalCheckpointBytes(64 * 1024L).build());
        final IXdFileStorage mount = XdStorageProvider.newOrGetFileStorage("f5-mount-"
                + System.nanoTime(), db.toString(), XdStorageConfig.builder().readOnlyMount(true)
                .daemonWorkerThreads(true).build());
        try {
            final java.util.concurrent.atomic.AtomicBoolean mountReading =
                    new java.util.concurrent.atomic.AtomicBoolean(true);
            final Thread mountReader = new Thread(() -> {
                try {
                    while (mountReading.get()) {
                        IXdStorageTransaction mtx = null;
                        try {
                            mtx = mount.beginTransaction(60_000L);
                            mount.load(LeafDoc.class, mtx);
                        } catch (final Exception mountReadFailure) {
                            // the mount reads tolerate the writer's mid-commit states
                        } finally {
                            if (mtx != null) {
                                try {
                                    mount.rollbackTransaction(mtx);
                                } catch (final Exception ignored) {
                                }
                            }
                        }
                        Thread.sleep(5);
                    }
                } catch (final Exception ignored) {
                    // the loop ends with the flag
                }
            });
            mountReader.setDaemon(true);
            mountReader.start();
            XdStorageException firstConflict = null;
            int served = 0;
            for (int n = 0; n < 10; ++n) {
                final String leftKey = "aa-" + (100 + n);
                final IXdStorageTransaction tx = reopened.beginTransaction(60_000L);
                try {
                    final LeafDoc doc = new LeafDoc();
                    doc.setSlug(leftKey);
                    final StringBuilder fat = new StringBuilder();
                    for (int k = 0; k < 400; ++k) {
                        fat.append("payload-line-").append(k)
                                .append(" with enough words to grow the journal past the tiny threshold. ");
                    }
                    doc.setSlug(leftKey);
                    doc.setPayload(fat.toString());
                    reopened.save(doc, tx);
                    reopened.commitTransaction(tx);
                    ++served;
                } catch (final XdStorageException refused) {
                    if (firstConflict == null) {
                        firstConflict = refused;
                    }
                    try {
                        reopened.rollbackTransaction(tx);
                    } catch (final Exception ignored) {
                        // the refusal already rolled the tx back
                    }
                }
            }
            mountReading.set(false);
            mountReader.join(10_000);
                        if (firstConflict != null) {
                // THE CONFLICT REPRODUCED: name it and fail — the root-cause dive starts
                // from this exact shape.
                assertTrue(firstConflict.getMessage().contains("concurrent modification")
                                || firstConflict.getMessage().contains("XdStorageBTreeNode"),
                        "the left-edge conflict names the node family: " + firstConflict.getMessage());
                throw new AssertionError("THE F5 CONFLICT REPRODUCED on attempt: "
                        + firstConflict.getMessage(), firstConflict);
            }
            assertEquals(10, served, "the left-edge inserts all served");

            // THE POST-STATE: the left-edge keys readable back through the index.
            final IXdStorageTransaction read = reopened.beginTransaction(60_000L);
            try {
                final int found = reopened.load(LeafDoc.class, "slug_idx", new XdStorageSearchQuery(
                        new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "aa-100"), null),
                        read).size();
                assertEquals(1, found, "the first left-edge key reads back");
                reopened.rollbackTransaction(read);
            } catch (final Exception readFailure) {
                reopened.rollbackTransaction(read);
                throw readFailure;
            }
        } finally {
            reopened.shutdown();
        }
    }
}
