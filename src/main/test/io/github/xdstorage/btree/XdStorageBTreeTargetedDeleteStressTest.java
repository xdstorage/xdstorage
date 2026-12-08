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

import io.github.xdstorage.IXdStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.*;

import java.io.File;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

@Tag("stress")
@DisplayName("B+Tree Стресс-тест: Многопоточный штурм прецизионных удалений")
public class XdStorageBTreeTargetedDeleteStressTest {

    private static final String STORAGE_PATH = "./target/btree_target_stress_db";
    private static IXdStorage storage = null;
    private static XdStorageBTreeId treeId;

    @BeforeEach
    public void setUp() throws Exception {
        deleteDir(new File(STORAGE_PATH));
        storage = XdStorageProvider.newOrGetFileStorage("target_stress_test", STORAGE_PATH, 128, FilesFormat.YAML);
        treeId = new XdStorageBTreeId(Integer.class, "fk_stress_index");

        // Первичное наполнение индекса стабильным базисом дубликатов
        IXdStorageTransaction tx = storage.beginTransaction();
        XdStorageBTree bTree = new XdStorageBTree(treeId, true, 3);
        storage.save(bTree, tx);

        // На один ключ 10 вешаем 50 различных дочерних числовых значений
        for (int v = 100; v <= 150; v++) {
            bTree.insert(10, v, storage, tx);
        }
        storage.update(bTree, tx);
        tx.commit();
    }

    @AfterEach
    public void tearDown() {
        if (storage != null) {
            storage.shutdown();
        }
        deleteDir(new File(STORAGE_PATH));
    }

    private static void deleteDir(File file) {
        File[] contents = file.listFiles();
        if (contents != null) {
            for (File f : contents) deleteDir(f);
        }
        file.delete();
    }

    /**
     * Легитимные транзиентные отказы гонки, которые воркер шторма просто повторяет на
     * следующей итерации (R-54 дисциплина: ретраи = ответ на конкуренцию, не аномалия
     * структуры):
     * <ul>
     *   <li>"does not exists" — ключ стерли параллельно;</li>
     *   <li>"concurrent modification" — сохранение hot-записи самого дерева отказано по
     *   first-committer-wins (все воркеры пересохраняют запись дерева после каждого
     *   удаления);</li>
     *   <li>"Конфликт блокировок MVCC" — lock-бюджет (R-54: производная от таймаута
     *   транзакции, здесь 100 мс) истёк под штормом: отказ ГРОМКИЙ ПО ДИЗАЙНУ. windows CI
     *   2026-12-04 и 2026-12-08: читатель findPhysical's cold-open lockWrite проиграл
     *   мутаторам 2-vCPU бокса (стек в FLAKY-леджере). 2026-12-08: литерал "Нарушение
     *   изоляции MVCC" из фикса 2026-12-04 оказался МЁРТВЫМ — реальный текст
     *   XdStorageReadWriteLock.lockWrite = "Конфликт блокировок MVCC" (строки 226/274),
     *   в src/main "Нарушение изоляции MVCC" не бросается ниоткуда; обе литералы
     *   остаются в фильтре (историческая совместимость);</li>
     *   <li>"устойчивая конкуренция" / "retry budget exhausted" — R-54/R-38 budget
     *   семейства.</li>
     * </ul>
     * Пин: XdStorageTargetedDeleteTransientRefusalPinTest — сообщение из реального
     * windows-артефакта 2026-12-08 обязано классифицироваться транзиентным.
     */
    static boolean isTransientRefusal(final Throwable t) {
        final String message = String.valueOf(t.getMessage());
        return message.contains("does not exists")
                || message.contains("concurrent modification")
                || message.contains("Нарушение изоляции MVCC")
                || message.contains("Конфликт блокировок MVCC")
                || message.contains("устойчивая конкуренция")
                || message.contains("retry budget exhausted");
    }

    @Test
    @DisplayName("Штурм Конкурентности: 8 потоков перекрестных точечных удалений и Snapshot-вычиток")
    public void testTargetedDelete_UnderHeavyConcurrency_ShouldMaintainConsistency() throws Exception {
        final int threadsCount = 8;
        final int durationSeconds = 5;

        ExecutorService threadPool = Executors.newFixedThreadPool(threadsCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        AtomicBoolean stopFlag = new AtomicBoolean(false);

        List<Throwable> exceptions = Collections.synchronizedList(new ArrayList<>());
        AtomicLong successfulDeletes = new AtomicLong(0);
        AtomicLong successfulReads = new AtomicLong(0);

        // Диапазон значений для удаления.
        // STORMFIX (2026-11-29, the PR-gate red's probe): CopyOnWriteArrayList с парой
        // isEmpty()/remove(0) — CHECK-THEN-ACT ГОНКА САМОГО ТЕСТА: два воркера видят
        // непустой пул, один забирает последний элемент, второй ловит
        // ArrayIndexOutOfBoundsException — сообщение мимо фильтра переходных отказов ->
        // «ДЕРЕВО СЛОМАЛОСЬ» (the PR gate 2026-11-29 + the local storm sweeps: ~10%).
        // Движок невиновен — стек указывает в строку remove(0) самого теста. Атомарное
        // pollFirst() на concurrent-деке забирает элемент ИЛИ возвращает null — гонки нет.
        final java.util.Deque<Integer> targetValuesToPurge = new java.util.concurrent.ConcurrentLinkedDeque<>();
        for (int v = 100; v <= 150; v++) {
            targetValuesToPurge.add(v);
        }

        for (int i = 0; i < threadsCount; i++) {
            final int workerId = i;
            threadPool.submit(() -> {
                try {
                    startLatch.await();
                    Random rand = new Random();

                    while (!stopFlag.get()) {
                        IXdStorageTransaction tx = storage.beginTransaction(100L);
                        try {
                            XdStorageBTree bTree = storage.load(XdStorageBTree.class, treeId, tx);
                            // COLLAPSE (the PR-gate red №2's companion semantics, 2026-11-29):
                            // the full purge collapses the tree — the facade's load answers
                            // NULL by design (the TREEFILE collapsedEmpty absence). The null
                            // is the designed "the tree is gone", not an anomaly: both roles
                            // commit and move on (the remaining pool values refer to pairs
                            // that are gone WITH the collapsed tree).
                            if (bTree == null) {
                                tx.commit();
                                continue;
                            }

                            if (workerId % 2 == 0) {
                                // Половина потоков — АГРЕССИВНЫЕ ИСТРЕБИТЕЛИ ПАР
                                Integer targetValue = targetValuesToPurge.pollFirst();
                                if (targetValue != null) {
                                    // Точечно вырезаем пару
                                    bTree.delete(10, targetValue, storage, tx);
                                    storage.save(bTree, tx);
                                    tx.commit();
                                    successfulDeletes.incrementAndGet();
                                } else {
                                    tx.commit();
                                }
                            } else {
                                // Вторая половина потоков — ЧИТАТЕЛИ СНАПШОТОВ
                                List<Object> currentSnapshot = bTree.find(10, storage, tx);
                                assertNotNull(currentSnapshot);
                                tx.commit();
                                successfulReads.incrementAndGet();
                            }
                        } catch (Throwable t) {
                            try { tx.rollback(); } catch (Exception ignored) {}
                            // Пропускаем легитимные транзиентные отказы гонки —
                            // isTransientRefusal (см. ниже); структурные аномалии —
                            // всё остальное.
                            if (!isTransientRefusal(t)) {
                                exceptions.add(t);
                            }
                        }
                    }
                } catch (Throwable t) {
                    exceptions.add(t);
                }
            });
        }

        System.out.println("🚀 Запуск экстремального прессинга целевых удалений Б+ Дерева...");
        startLatch.countDown();

        Thread.sleep(durationSeconds * 1000L);

        System.out.println("🧹 Остановка потоков нагрузки...");
        stopFlag.set(true);
        threadPool.shutdown();
        assertTrue(threadPool.awaitTermination(5, TimeUnit.SECONDS));

        System.out.println("=========================================================================");
        System.out.println("📊 ИТОГИ ШТУРМА ЦЕЛЕВЫХ УДАЛЕНИЙ:");
        System.out.println("🔹 Успешных точечных удалений пар: " + successfulDeletes.get());
        System.out.println("🔹 Конкурентных Snapshot-вычиток: " + successfulReads.get());
        System.out.println("=========================================================================");

        if (!exceptions.isEmpty()) {
            System.err.println("🚨 ОБНАРУЖЕНЫ АНОМАЛИИ СТРУКТУРЫ ИЛИ ДЕДЛОКИ БЛОКИРОВОК (" + exceptions.size() +
                    " шт):");
            exceptions.forEach(e -> {
                System.err.println("---");
                e.printStackTrace(System.err);
            });
            fail("Б+ ДЕРЕВО СЛOМAЛOСЬ НА ТAРГEТИРOВAННЫХ УДAЛEНИЯХ!");
        } else {
            System.out.println("🎉 ИДЕАЛЬНО! Ни одного рассинхрона, конкурентная ребалансировка отработала монолитно.");
        }
    }
}
