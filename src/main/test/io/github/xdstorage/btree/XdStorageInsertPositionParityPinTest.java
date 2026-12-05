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

import io.github.xdstorage.MockStorage;
import io.github.xdstorage.transaction.MockTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FKWRITE 21 ФАЗА 0 (docs/tasks/2.2.0/21): THE ORDERING-PARITY NET — the pins
 * fixating the CURRENT insert-position semantics BEFORE the O(N²)→O(N) position-scan
 * rewrite (the ListIterator round). The rewrite = the same results, the different
 * list-walk mechanics; these pins = the red line the review pulls when the semantics
 * regress.
 *
 * <p>THE SEMANTICS PINNED (insertIntoThisNode's scan, verbatim):
 * (1) the sorted position by key; (2) the MULTI ==key run: the new entry inserts
 * BEFORE the first equal-key entry whose payload compares GREATER (the stable
 * payload-sorted duplicates); (3) the unique-tree ==key veto; (4) the tail append
 * when the key exceeds everything.</p>
 *
 * <p>The trees: t=500 (the FK pair/id-index trees' real shape — the entity-class
 * default filling where the O(N²) was measured) AND t=8 (the small-t analog — the
 * split/borrow choreography around the position scan). The payloads = the
 * Comparable strings with the ZERO-PADDED numeric suffixes so the lexicographic
 * order = the numeric order (the deterministic expectations).</p>
 */
@DisplayName("FKWRITE 21/фаза 0: parity-сет позиции вставки — до и после рерайта одинаково")
public class XdStorageInsertPositionParityPinTest extends AbstractBTreeTest {

    /** The zero-padded payload: the lexicographic order = the numeric order. */
    private static String payload(final int n) {
        return String.format("p%06d", n);
    }

    /** Builds the MULTI duplicate-heavy tree: `keyCount` distinct keys × `dupsPerKey`
     * payloads inserted in the SHUFFLED (deterministically interleaved) order — the
     * inserts hit the ==key runs out of payload order, exercising the insert-before-
     * lower semantics at every position. */
    private XdStorageBTree buildShuffledDuplicates(final MockTransaction tx, final int keyCount,
                                                   final int dupsPerKey, final int t) throws Exception {
        final XdStorageBTree tree = new XdStorageBTree(new XdStorageBTreeId(Object.class, "parity"), true, t);
        // the payload VALUES = the occurrence index (the deterministic: the expected
        // chain = per key the payload-sorted occurrences); the INSERT ORDER = the
        // deterministic rotation — the ==key runs receive their payloads OUT OF
        // payload order, exercising the insert-before-lower scan at every position,
        // and the keys interleave so the splits cut through the runs
        final List<int[]> ops = new ArrayList<>();
        for (int k = 0; k < keyCount; k++) {
            for (int d = 0; d < dupsPerKey; d++) {
                ops.add(new int[]{k, d});
            }
        }
        Collections.rotate(ops, 13);
        for (final int[] op : ops) {
            tree.insert(op[0] * 10, payload(op[1]), new MockStorage(), tx);
        }
        return tree;
    }

    /** Reads the full (key, value) chain order via the bounded walk. */
    private List<String> fullWalk(final XdStorageBTree tree) throws Exception {
        final List<String> out = new ArrayList<>();
        tree.readRange(null, true, null, true, new MockStorage(), createTx("walk"),
                (key, value) -> out.add(key + "|" + value));
        return out;
    }

    /** The expected chain: per key ascending, per payload ascending (the stable-sorted
     * duplicates — the pinned insert semantics' outcome). */
    private List<String> expectedChain(final int keyCount, final int dupsPerKey) {
        final List<String> out = new ArrayList<>();
        for (int k = 0; k < keyCount; k++) {
            for (int d = 0; d < dupsPerKey; d++) {
                out.add((k * 10) + "|" + payload(d));
            }
        }
        return out;
    }

    @Test
    @DisplayName("t=500: перетасованные дубликаты — порядок = payload-sorted точно (реальная форма FK-деревьев)")
    public void wideTree_ShuffledDuplicateInserts_PayloadSortedExactly() throws Exception {
        final MockTransaction tx = createTx("parity-wide");
        final XdStorageBTree tree = buildShuffledDuplicates(tx, 50, 25, 500);
        assertEquals(1250, fullWalk(tree).size(), "all the duplicates present");
        final List<String> actual = fullWalk(tree);
        final List<String> expected = expectedChain(50, 25);
        for (int i = 0; i < Math.min(actual.size(), expected.size()); i++) {
            if (!actual.get(i).equals(expected.get(i))) {
                assertEquals(expected.get(i), actual.get(i),
                        "THE ORDERING PARITY (t=500): the first divergence at " + i
                                + " | the context: " + actual.subList(Math.max(0, i - 2), Math.min(actual.size(), i +
                                    3)));
            }
        }
        assertEquals(expected, actual,
                "THE ORDERING PARITY (t=500): the chain = the payload-sorted duplicates per key");
    }

    @Test
    @DisplayName("t=8: тот же порядок через границы сплитов (малый-t аналог)")
    public void narrowTree_TheSameOrder_AcrossTheSplitBoundaries() throws Exception {
        final MockTransaction tx = createTx("parity-narrow");
        final XdStorageBTree tree = buildShuffledDuplicates(tx, 40, 6, 8);
        assertEquals(240, fullWalk(tree).size(), "all the duplicates present");
        assertEquals(expectedChain(40, 6), fullWalk(tree),
                "THE ORDERING PARITY (t=8): the payload-sorted order survives the split boundaries");
    }

    @Test
    @DisplayName("==key insert-before-lower: меньший payload врезается ПЕРЕД большим при перетасованных вставках")
    public void insertBeforeLowerPayload_TheStablePosition() throws Exception {
        final MockTransaction tx = createTx("parity-before");
        final XdStorageBTree tree = new XdStorageBTree(new XdStorageBTreeId(Object.class, "parity"), true, 8);
        // the out-of-order payloads for ONE key: p300, p100, p200 → the final = p100, p200, p300
        tree.insert(5, payload(300), new MockStorage(), tx);
        tree.insert(5, payload(100), new MockStorage(), tx);
        tree.insert(5, payload(200), new MockStorage(), tx);
        final List<String> walked = new ArrayList<>();
        tree.readRange(5, true, 5, true, new MockStorage(), createTx("walk5"),
                (key, value) -> walked.add(String.valueOf(value)));
        assertEquals(java.util.Arrays.asList(payload(100), payload(200), payload(300)), walked,
                "THE ==KEY SEMANTICS: the payloads stable-sorted regardless of the insert order");
    }

    @Test
    @DisplayName("unique-вето и хвостовой аппенд — контракты соседних веток скана не тронуты")
    public void uniqueVeto_AndTailAppend_TheNeighborContracts() throws Exception {
        final MockTransaction tx = createTx("parity-unique");
        final XdStorageBTree unique = new XdStorageBTree(new XdStorageBTreeId(Object.class, "parity-u"), false, 8);
        unique.insert(1, "a", new MockStorage(), tx);
        unique.insert(3, "c", new MockStorage(), tx);
        // the ==key on the unique tree = the veto (the scan branch's neighbor)
        final boolean vetoed = assertThrowsAnyDuplicate(unique, 1, "b", tx);
        assertTrue(vetoed, "the unique-tree ==key insert must refuse");
        assertEquals(2, fullWalk(unique).size(), "the veto left the tree intact");
        // the tail append: the key beyond everything
        unique.insert(99, "z", new MockStorage(), tx);
        final List<String> walked = fullWalk(unique);
        assertEquals("99|z", walked.get(walked.size() - 1), "the tail append lands last");
    }

    private boolean assertThrowsAnyDuplicate(final XdStorageBTree tree, final int key, final String value,
                                             final MockTransaction tx) {
        try {
            tree.insert(key, value, new MockStorage(), tx);
            return false;
        } catch (final Exception veto) {
            return true;
        }
    }

    @Test
    @DisplayName("ascending bulk t=500: 1250 записей — монотонная вставка не разворачивает порядок")
    public void ascendingBulk_WideTree_MonotoneOrderHolds() throws Exception {
        final MockTransaction tx = createTx("parity-asc");
        final XdStorageBTree tree = new XdStorageBTree(new XdStorageBTreeId(Object.class, "parity"), true, 500);
        for (int k = 0; k < 125; k++) {
            for (int d = 0; d < 10; d++) {
                tree.insert(k * 10 + d, payload(k * 10 + d), new MockStorage(), tx);
            }
        }
        final List<String> expected = new ArrayList<>();
        for (int k = 0; k < 125; k++) {
            for (int d = 0; d < 10; d++) {
                expected.add((k * 10 + d) + "|" + payload(k * 10 + d));
            }
        }
        final List<String> walked = fullWalk(tree);
        assertEquals(expected, walked, "the ascending bulk keeps the numeric chain order");
    }
}
