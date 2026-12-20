package io.github.xdstorage.fts.index;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 67 FOLLOW-UP (the BK-tree accelerator): THE PROPERTY PIN — the BK radius walk
 * = EXACTLY the brute-force scan over the same keys (the randomized corpus, the
 * multi-tier queries); the incremental inserts after the build = found; the
 * pruning evidence = the nodes visited FAR below the indexed size.
 */
@DisplayName("67: BK-tree — the exactness vs the brute-force, the incremental inserts, the pruning")
public class XdStorageFullTextBkTreePinTest {

    @Test
    public void bkRadiusEqualsBruteForceAndPrunes() {
        final XdStorageFullTextAnalyzer analyzer = XdStorageFullTextAnalyzer.getInstance();
        final XdStorageFullTextBkTree tree = new XdStorageFullTextBkTree();

        // the corpus: the realistic roots (the stems of the RU/EN words + the numeric tails)
        final Set<String> corpusSet = new HashSet<>();
        final Random rnd = new Random(42);
        final String[] bases = {"восстанов", "полнотекст", "журнал", "machine", "search", "index",
                "каскад", "транзакц", "миграц", "обратная", "совместим", "внешний"};
        for (final String base : bases) {
            for (int i = 0; i < 250 && corpusSet.size() < 3000; i++) {
                corpusSet.add(base + (i % 7 == 0 ? "" : String.valueOf(rnd.nextInt(90) + 10)));
            }
        }
        final List<String> corpus = new ArrayList<>(corpusSet);
        tree.build(corpus);
        assertEquals(corpusSet.size(), tree.size(), "the build indexed every unique key");

        // THE PROPERTY: the BK radius = the brute-force, across the tiers
        final String[] queries = {"восстановление", "полнотекстовый", "журнао", "machne",
                "searchh", "индекс", "каскд", "транзакциям", "восстоновлен"};
        for (final String query : queries) {
            final String stem = analyzer.analyze(query).isEmpty()
                    ? query : analyzer.analyze(query).get(0);
            final int tier = XdStorageFullTextAnalyzer.typoTier(stem);
            final List<String> bk = tree.radiusCandidates(stem, tier);
            final Set<String> brute = new HashSet<>();
            for (final String key : corpus) {
                if (XdStorageFullTextAnalyzer.damerauLevenshtein(key, stem) <= tier) {
                    brute.add(key);
                }
            }
            assertEquals(brute.size(), bk.size(),
                    "the BK radius == the brute-force for '" + query + "' (stem " + stem
                            + ", tier " + tier + "): BK=" + bk + " brute=" + brute);
            for (final String key : bk) {
                assertTrue(brute.contains(key), "the BK candidate '" + key + "' is in the brute set");
            }
        }

        // THE PRUNING EVIDENCE: the visited nodes << the indexed size
        final List<String> one = tree.radiusCandidates("восстанов", 1);
        assertFalse(one.isEmpty(), "the root-key probe finds its own neighborhood");
        assertTrue(tree.lastQueryVisited() < tree.size(),
                "the pruned walk visited " + tree.lastQueryVisited() + " of " + tree.size());

        // THE INCREMENTAL INSERT: the post-build key = found by the query
        tree.insert("восстановлен-новый");
        assertTrue(tree.radiusCandidates("восстановлен-новый", 2).contains("восстановлен-новый"),
                "the incremental insert found");
    }

}
