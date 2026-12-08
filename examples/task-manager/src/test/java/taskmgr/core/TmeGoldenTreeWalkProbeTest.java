package taskmgr.core;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.btree.XdStorageBTree;
import io.github.xdstorage.btree.XdStorageBTreeId;
import io.github.xdstorage.search.key.XdStorageSearchIndexKey;
import org.junit.jupiter.api.Test;
import taskmgr.GoldenFolders;
import taskmgr.model.Task;
import taskmgr.model.TaskStatus;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ФАЗА 1 ТМЕ10–12 (docs/tasks/2.3.0/08, вопрос владельца E10.2): «дерево, навигируемое одним
 * порядком и уложенное другим — выдаёт ли себя в проходе ключей каждого уровня?» Ответ
 * измеряется на golden-копии: полный обход листовой цепи поискового дерева ({@code readRange}
 * от firstLeaf — тот же порядок, в котором дерево SERVится сканам и диапазонам) и проверка
 * последовательности ключей против двух порядков:
 * <ul>
 *   <li>SERVING — компаратор, которым дерево навигируется ПОСЛЕ фикса TME9 (имя-строковый
 *   порядок для enum-ключей, алфавитный);</li>
 *   <li>DECLARATION — порядок объявления enum, которым дерево УЛОЖЕНО pre-fix движком.</li>
 * </ul>
 * Факт идёт в 08 и определяет слой детектора фазы 2. Golden-папка открывается на КОПИИ
 * (GoldenFolders.copy) — стенд не трогается.
 */
class TmeGoldenTreeWalkProbeTest {

    /** Компаратор, которым дерево SERVится post-fix: имя-строковый порядок для enum-ключей. */
    private static final Comparator<Object> SERVING = (a, b) ->
            String.valueOf(a).compareTo(String.valueOf(b));

    /** Компаратор, которым дерево уложено pre-fix: порядок объявления enum. */
    private static final Comparator<Object> DECLARATION = (a, b) -> {
        final Integer left = declarationOrdinal(a);
        final Integer right = declarationOrdinal(b);
        if (left != null && right != null) {
            return left.compareTo(right);
        }
        return String.valueOf(a).compareTo(String.valueOf(b));
    };

    private static Integer declarationOrdinal(final Object key) {
        for (final TaskStatus status : TaskStatus.values()) {
            if (status.name().equals(String.valueOf(key))) {
                return status.ordinal();
            }
        }
        return null;
    }

    @Test
    void theGoldenTreeBetraysItsLayoutInALevelWalk() throws Exception {
        final Path folder = GoldenFolders.copy("tme9-golden",
                Files.createTempDirectory("tme-probe").resolve("golden"));
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("tme-probe",
                folder.toString(), XdStorageConfig.builder().build());
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                final XdStorageBTree searchTree = storage.load(XdStorageBTree.class,
                        new XdStorageBTreeId(Task.class, "by_status"), tx);

                // ── ЛИСТОВОЙ УРОВЕНЬ, посегментно. Сначала прогрев цепи (readRange —
                // prewarm разрешает стабы в канонические инстансы и чинит слоты
                // firstLeaf/next), затем обход цепи (firstLeaf → next) — тот же порядок, в
                // котором сканы/диапазоны идут по дереву.
                searchTree.readRange(null, true, null, true, storage, tx, (key, value) -> { });
                final List<List<Object>> leaves = new ArrayList<>();
                for (io.github.xdstorage.btree.XdStorageBTreeNode leaf = searchTree.getFirstLeaf();
                     leaf != null;
                     leaf = leaf.getNextTreeNodeOnThisLevel()) {
                    final List<Object> values = new ArrayList<>();
                    for (final Comparable key : leaf.getKeys()) {
                        values.add(((XdStorageSearchIndexKey) key).getValue());
                    }
                    leaves.add(values);
                }

                int intraLeafViolations = 0;
                int acrossLeafViolations = 0;
                final List<Object> previousLeafTail = new ArrayList<>();
                for (final List<Object> leafValues : leaves) {
                    intraLeafViolations += countViolations(leafValues, SERVING);
                    if (!previousLeafTail.isEmpty() && !leafValues.isEmpty()
                            && SERVING.compare(previousLeafTail.get(previousLeafTail.size() - 1),
                                    leafValues.get(0)) > 0) {
                        ++acrossLeafViolations;
                    }
                    if (!leafValues.isEmpty()) {
                        previousLeafTail.clear();
                        previousLeafTail.add(leafValues.get(leafValues.size() - 1));
                    }
                }

                int total = 0;
                for (final List<Object> leafValues : leaves) {
                    total += leafValues.size();
                }

                System.out.println("PROBE leaves: " + leaves.size() + ", entries: " + total);
                for (int i = 0; i < leaves.size(); ++i) {
                    System.out.println("PROBE leaf " + (i + 1) + ": " + leaves.get(i).size()
                            + " entries, head=" + leaves.get(i).subList(0,
                            Math.min(6, leaves.get(i).size())));
                }
                System.out.println("PROBE serving-comparator violations: intra-leaf="
                        + intraLeafViolations + ", across-leaf=" + acrossLeafViolations);

                // ФАКТ (детектируемость, вопрос E10.2): несоответствие выдает себя ВНУТРИ
                // КАЖДОГО листа — OPEN…OPEN,DONE…DONE нарушает имя-строковый порядок до
                // всяких межузловых указателей (в каждом листе: OPEN-пары уложены ПЕРЕД
                // DONE-парами — порядок объявления; serving-порядок алфавитный требует
                // DONE раньше OPEN). Детектор фазы 2 = проверка упорядоченности ключей
                // КАЖДОГО листа, межузловые указатели не нужны.
                assertTrue(intraLeafViolations >= leaves.size(),
                        "every golden leaf must betray the misorder INTERNALLY against the serving "
                                + "(name-string) order — the detector needs no inter-node pointers");
                // ФАКТ (граница листов согласована): DONE → OPEN через границу — алфавитно
                // корректно (D < O); вся проблема — внутри листов.
                assertEquals(0, acrossLeafViolations,
                        "the leaf boundary is serving-consistent — the misorder is purely intra-leaf");
            } finally {
                storage.rollbackTransaction(tx);
            }
        } finally {
            storage.shutdown();
        }
    }

    private static int countViolations(final List<Object> keys, final Comparator<Object> comparator) {
        int violations = 0;
        for (int i = 1; i < keys.size(); ++i) {
            if (comparator.compare(keys.get(i - 1), keys.get(i)) > 0) {
                ++violations;
            }
        }
        return violations;
    }
}
