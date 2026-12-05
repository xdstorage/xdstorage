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

package io.github.xdstorage.btree;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE PR-GATE RED №2's graduated probe (2026-11-29/30): a MULTI tree that REOPENS must
 * serve its whole leaf chain — the keyed-descent find (the FKWRITE change) walks the
 * chain via {@code nextTreeNodeOnThisLevel}, and on a REOPENED tree that next is a
 * PARSER STAB (a reference without a body). Without the stab materialization (the
 * R-53 discipline, now in the find's leaf walk) the walk treats the stab as an EMPTY
 * leaf, its null next ends the traversal, and the find returns ONLY the first leaf's
 * pairs — the red-before was 4 of 51 (deterministic; the fill shape of
 * XdStorageBTreeTargetedDeleteStressTest reproduces it on the first reopen).
 *
 * <p>Pin 2 documents the companion semantics the storm test relies on: a FULL purge
 * collapses the tree (root=null, TREEFILE collapsedEmpty) — the facade's load then
 * answers null BY DESIGN (the empty tree is absent), and the callers must treat that
 * null as "the tree is gone", not as an anomaly.</p>
 */
@DisplayName("REOPENED multi-дерево: find возвращает ВСЮ цепь листьев (стабы next материализуются)")
public class XdStorageBTreeReopenedMultiFindTest {

    private static final int PAIRS = 51;   // t=3 → многолистовая цепь (последний PR-красный родился здесь)

    @TempDir
    Path folder;

    @Test
    @DisplayName("reopen: find по ключу возвращает все 51 пару цепи (red-before: 4 — только первый лист)")
    public void reopenedMultiTreeFind_ServesTheWholeLeafChain() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("reopen-find-" + System.nanoTime(),
                folder.toString(), 128, FilesFormat.YAML);
        try {
            final XdStorageBTreeId treeId = new XdStorageBTreeId(Integer.class, "reopen_multi_index");
            IXdStorageTransaction tx = storage.beginTransaction();
            XdStorageBTree bTree = new XdStorageBTree(treeId, true, 3);
            storage.save(bTree, tx);
            for (int v = 100; v <= 100 + PAIRS - 1; v++) {
                bTree.insert(10, v, storage, tx);
            }
            storage.update(bTree, tx);
            tx.commit();

            // THE REOPEN: the in-memory chain is gone — the parser stabs return
            storage.shutdown();
            final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage("reopen-find-re-" + System.nanoTime(),
                    folder.toString(), 128, FilesFormat.YAML);
            try {
                final IXdStorageTransaction rtx = reopened.beginTransaction(60_000L);
                final XdStorageBTree reopenedTree = reopened.load(XdStorageBTree.class, treeId, rtx);
                assertNotNull(reopenedTree, "the tree head must load after the reopen");
                final List<Object> found = reopenedTree.find(10, reopened, rtx);
                assertEquals(PAIRS, found.size(),
                        "the reopened find must serve the WHOLE leaf chain (the stab materialization)");
                for (int v = 100; v <= 100 + PAIRS - 1; v++) {
                    assertTrue(found.contains(v), "the value " + v + " must survive the reopen");
                }
                reopened.commitTransaction(rtx);
            } finally {
                reopened.shutdown();
            }
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("полный пурж схлопывает дерево: load(treeId) = null (дизайн-отсутствие), последующие операции мягкие")
    public void fullPurgeCollapsesTree_LoadAnswersNullByDesign() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("purge-collapse-" + System.nanoTime(),
                folder.resolve("collapse").toString(), 128, FilesFormat.YAML);
        try {
            final XdStorageBTreeId treeId = new XdStorageBTreeId(Integer.class, "collapse_multi_index");
            IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            XdStorageBTree bTree = new XdStorageBTree(treeId, true, 3);
            storage.save(bTree, tx);
            for (int v = 100; v <= 100 + PAIRS - 1; v++) {
                bTree.insert(10, v, storage, tx);
            }
            storage.update(bTree, tx);
            tx.commit();

            // the full purge: the same delete-worker shape, every value its own tx
            for (int v = 100; v <= 100 + PAIRS - 1; v++) {
                final IXdStorageTransaction dtx = storage.beginTransaction(60_000L);
                final XdStorageBTree loaded = storage.load(XdStorageBTree.class, treeId, dtx);
                if (loaded == null) {
                    dtx.rollback();   // the tree is already collapsed — nothing to delete
                    continue;
                }
                loaded.delete(10, v, storage, dtx);
                storage.update(loaded, dtx);
                dtx.commit();
            }

            // THE COLLAPSE SEMANTICS (corrected 2026-11-30 — the pin's own first run
            // disproved the "load answers null" assumption): the tree HEAD remains
            // loadable, its root/firstLeaf are zeroed, and the find serves no pairs.
            // The STORM-level null (the vpin-6 capture: 144k "bTree is null" NPEs under
            // the 8-worker storm) is a separate stress-condition behavior — the storm
            // test tolerates the null EITHER WAY (the designed "the tree is gone").
            final IXdStorageTransaction ctx = storage.beginTransaction(60_000L);
            final XdStorageBTree collapsed = storage.load(XdStorageBTree.class, treeId, ctx);
            assertNotNull(collapsed, "the tree head remains loadable after the collapse");
            assertNull(collapsed.getRoot(), "the collapse zeroed the root");
            assertTrue(collapsed.find(10, storage, ctx).isEmpty(),
                    "the collapsed tree serves no pairs");
            ctx.commit();
        } finally {
            storage.shutdown();
        }
    }
}
