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

package io.github.xdstorage.fts.index;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 67 FOLLOW-UP: THE BK-TREE over the catalogue's root keys — the typo-scan
 * accelerator. The phase-2 Damerau scan iterated the ENTIRE roots map per query
 * stem (the O(roots) distance computations; ~ms at 14k roots, the linear tax at
 * the 100k-root bases). The BK-tree (Burkhard–Keller 1973) indexes the keys by
 * their metric (the Damerau–Levenshtein distance) and answers the
 * radius query in the pruned walk: a subtree is skipped when its edge distance
 * proves every descendant outside the radius.
 *
 * <p><b>Lifecycle:</b> the tree builds lazily at the first typo query (the
 * snapshot of the catalogue's roots), the runtime {@link #insert}s keep it
 * exact (the catalogue's {@code putIfAbsent} routes here), and a wholesale
 * roots replacement (the load-at-open, the rebuild) resets it via
 * {@link #reset()} — the next typo query rebuilds from the new snapshot. The
 * dead keys (the fold-evicted roots) may linger as the extra candidates: the
 * caller verifies each candidate against the live map, so they cost the probe
 * time only, never the correctness.</p>
 *
 * <p><b>Thread safety:</b> the build and the inserts = synchronized (the single
 * writer discipline of the FTS embed path); the radius walk = lock-free over
 * the ConcurrentHashMap node structures (the walk may observe the mid-insert
 * branch = the same eventual-consistency window the catalogue itself has).</p>
 */
public final class XdStorageFullTextBkTree {

    private static final Logger log = LoggerFactory.getLogger(XdStorageFullTextBkTree.class);

    /** Creates the empty tree; the terms register at the insert time. */
    public XdStorageFullTextBkTree() {
    }

    /** The node: the key + the edges keyed by the distance to it. */
    private static final class Node {
        final String key;
        final Map<Integer, Node> children = new ConcurrentHashMap<>();

        Node(final String key) {
            this.key = key;
        }
    }

    private volatile Node root;
    private volatile int size;
    /** The probe evidence (the phase report): the nodes visited by the last query. */
    private volatile long lastQueryVisited;

    /** The bulk build from the key snapshot (the catalogue's roots at the first
     * @param keys the keys value
     *  typo query). The subsequent inserts = incremental. */
    public synchronized void build(final Iterable<String> keys) {
        root = null;
        size = 0;
        for (final String key : keys) {
            insertInternal(key);
        }
        log.debug("BK-tree built: {} roots indexed", size);
    }

    /** Resets the tree (the wholesale roots replacement) — the next typo query
     *  rebuilds from the new snapshot. */
    public synchronized void reset() {
        root = null;
        size = 0;
    }

    /** The incremental insert; no-op when the key = already present (the tree
      * @param key the key
     *  holds the unique keys — the catalogue's putIfAbsent contract). */
    public synchronized void insert(final String key) {
        insertInternal(key);
    }

    private void insertInternal(final String key) {
        if (root == null) {
            root = new Node(key);
            size = 1;
            return;
        }
        Node current = root;
        while (true) {
            final int distance = XdStorageFullTextAnalyzer.damerauLevenshtein(current.key, key);
            if (distance == 0) {
                return;   // the duplicate
            }
            final Node child = current.children.get(distance);
            if (child == null) {
                current.children.put(distance, new Node(key));
                size++;
                return;
            }
            current = child;
        }
    }

    /** The pruned radius walk: all the indexed keys within {@code radius} edits
     *  of {@code query} (the candidate set — the caller verifies against the
     *  live map).
     * @param query  the query term
     * @param radius the maximum edit distance
     * @return the candidate keys within the radius (the unverified superset)
     */
    public List<String> radiusCandidates(final String query, final int radius) {
        final List<String> out = new ArrayList<>();
        final Node current = root;
        if (current == null) {
            return out;
        }
        lastQueryVisited = 0;
        walk(current, query, radius, out);
        return out;
    }

    private void walk(final Node node, final String query, final int radius, final List<String> out) {
        lastQueryVisited++;
        final int distance = XdStorageFullTextAnalyzer.damerauLevenshtein(node.key, query);
        if (distance <= radius) {
            out.add(node.key);
        }
        // THE BK PRUNING: the subtree edge d can contain the radius-matches only
        // when |d(node,query) - edge| <= radius; the rest of the edge bucket = pruned.
        for (final Map.Entry<Integer, Node> edge : node.children.entrySet()) {
            if (Math.abs(distance - edge.getKey()) <= radius) {
                walk(edge.getValue(), query, radius, out);
            }
        }
    }

    /** The indexed key count (the staleness probe for the caller).
     * @return the size
     */
    public int size() {
        return size;
    }

    /** The nodes visited by the last radius query (the perf evidence).
     * @return the last query visited
     */
    public long lastQueryVisited() {
        return lastQueryVisited;
    }
}
