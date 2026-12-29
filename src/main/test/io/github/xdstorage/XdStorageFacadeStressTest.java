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

package io.github.xdstorage;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.*;

import java.io.File;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("4. Комплексный ультра-стресс тест фасада СУБД и Б+Дерево индексов")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@Tag("stress")
public class XdStorageFacadeStressTest extends AbstractXdStorageTest {

    private static final Logger log = LogManager.getLogger(XdStorageFacadeStressTest.class);
    private static IXdFileStorage realStorage;
    private static final String STORAGE_DIR = "./target/facade_stress_db";

    @BeforeAll
    public static void initRealStorage() {
        deleteDir(new File("./facade_stress_db"));
        // TASK 18 (the journal-parallel FCW): the mass-parallel workers + the
        // search-index journal ON = the XdStorageBTree FCW between the worker
        // transactions (the whole-tree object per tx = the structural collision)
        // = THE TASK 18 BLOCKER, confirmed by this test on the CI. The stress =
        // the NON-journal parallel path (the default config = the journal OFF)
        // — the journal-parallel shape = the gated pin (the flip test) until
        // the W-4b completion slice lands.
        realStorage = XdStorageProvider.newOrGetFileStorage("filetest", "./facade_stress_db", 128,
                io.github.xdstorage.serialization.FilesFormat.YAML,
                new io.github.xdstorage.XdStorageConfig.Builder()
                        .searchIndexJournalWrites(false).build());
    }

    @AfterAll
    public static void destroyRealStorage() {
        if (realStorage != null) {
            realStorage.shutdown();
        }
//        deleteDir(new File(STORAGE_DIR));
    }

    @Test
    @Order(1)
    @DisplayName("Штурм СУБД: 20 параллельных потоков, лавина Б+Дерево сплитов и тотальный пурдж базы")
    public void testFacade_MassParallelMutationsAndTotalPurge() throws Exception {
        // R-41: штурм реально выполняется (раньше latch-баг оставлял воркеры спать вечно,
        // а пурдж гонялся по пустой базе 100 раз). Полный масштаб 100×2000 = 200k транзакций
        // не помещается в бюджет тест-сьюты — выбираем репрезентативный штурм ~10k транзакций.
        final int threadCount = 20;
        final int itemsPerThread = 400;
        final int totalItems = threadCount * itemsPerThread;

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch finishLatch = new CountDownLatch(threadCount);

        List<Throwable> exceptions = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger successfulInserts = new AtomicInteger(0);

        log.info("=== ФАЗА 1: ЗАПУСК ПАРАЛЛЕЛЬНОГO ШТУРМА БАЗЫ ДАННЫХ (ЛАВИНА СПЛИТOВ) ===");

        // Шаг 1: Запускаем 20 транзакционных воркеров в параллельных потоках
        for (int i = 0; i < threadCount; i++) {
            final int workerId = i;
            executor.submit(() -> {
                try {
                    // 1. Барьер одновременного старта: все 20 потоков замирают здесь
                    // и одновременно стреляют в базу по сигналу startLatch.countDown()
                    startLatch.await();

                    for (int j = 0; j < itemsPerThread; j++) {
                        // Математически вычисляем уникальный ID для каждого объекта
                        long uniqueId = (long) workerId * itemsPerThread + j + 1;

                        // STORMFIX (2026-11-30, the 2-core pin): параллельные вставки пишут
                        // ОБЩУЮ запись id-индекса класса — спроектированный first-committer-wins
                        // отказывает часть из них («concurrent modification» на записи дерева),
                        // и тест падал, не ретрая. Канон дома (драйвер/task-33): FCW — штатный
                        // ответ, приложение РЕТРАИТ: откат + повтор ТОЙ ЖЕ вставки с бэкоффом.
                        // Ассерт «все N закоммичены» остаётся честным — вставки не теряются,
                        // они сериализуются ретраями; прочие исключения по-прежнему валидны
                        // только здесь.
                        int attempts = 0;
                        while (true) {
                            attempts++;
                            IXdStorageTransaction tx = realStorage.beginTransaction(15000L);
                            try {
                                ClassPolicyEntity entity = new ClassPolicyEntity();
                                entity.setId(uniqueId);
                                entity.setValue("Initial_Value_Worker_" + workerId + "_" + j);

                                // АКТИВАЦИЯ ТЕНЕВОГО БУФЕРА: Запись перехватывается индексным ресурсом
                                // и атомарно складывается в карту XdStorageBTreeBufferRegistry
                                realStorage.save(entity, tx);

                                // ФИКСАЦИЯ КOММИТА: Менеджер транзакций вызывает XdStorageBTreeFlushOrchestrator,
                                // дельты из буфера «смываются» в физические ноды Б+ Дерева, и транзакция закрывается!
                                tx.commit();
                                successfulInserts.incrementAndGet();
                                break;
                            } catch (Throwable t) {
                                // Если локер дерева выкинул таймаут или дедлок — fail-safe откатываем сессию
                                tx.rollback();
                                final String m = String.valueOf(t.getMessage());
                                if (m.contains("concurrent modification") && attempts <= 50) {
                                    Thread.sleep(5L * Math.min(attempts, 10));
                                    continue;   // сериализация через ретрай той же вставки
                                }
                                throw t;
                            }
                        }
                    }
                } catch (Throwable t) {
                    // Потокобезопасно собираем любые ошибки для финального ассерта JUnit
                    exceptions.add(t);
                } finally {
                    // Отпускаем счетчик завершения потока
                    finishLatch.countDown();
                }
            });
        }

        // Шаг 2: снимаем барьер старта и ждем завершения ВСЕХ воркеров до пурджа
        startLatch.countDown();
        finishLatch.await();

        // Все ошибки воркеров (таймауты блокировок, дедлоки) валидны только здесь
        if (!exceptions.isEmpty()) {
            fail("🚨 Воркеры штурма упали с исключениями!", exceptions.get(0));
        }
        assertEquals(totalItems, successfulInserts.get(), "Не все вставки штурма закоммичены!");

        // Пул не должен держать JVM после теста
        executor.shutdownNow();

        // =========================================================================
        // ФАЗА 3: ТОТАЛЬНАЯ АТОМАРНАЯ АННИГИЛЯЦИЯ БАЗЫ ДАННЫХ (ПУРДЖ)
        // =========================================================================
        log.info("=== ФАЗА 3: ЗАПУСК МОНОЛИТНОЙ ОЧИСТКИ ВСЕЙ БАЗЫ ДАННЫХ (ЛАВИНА СЖАТИЙ) ===");
        IXdStorageTransaction txPurge = realStorage.beginTransaction(20000L);
        try {
            Collection<ClassPolicyEntity> entitiesToPurge = realStorage.load(ClassPolicyEntity.class, txPurge);
            log.info("Выкашиваем ярусы Б+Дерева до самого корня. Элементов к удалению: " + entitiesToPurge.size());

            for (ClassPolicyEntity entity : entitiesToPurge) {
                // Лавинообразно стираем ключи, заставляя ноды рекурсивно объединяться (join)
                realStorage.delete(entity, txPurge);
            }

            // Финальный монолитный коммит пурджа: вся база атомарно схлопывается в один пустой корень!
            txPurge.commit();
            log.info("=== МOНOЛИТНАЯ ОЧИСТКА БАЗЫ ЗАВЕРШЕНА УСПЕШНО ===");
        } catch (Throwable t) {
            txPurge.rollback();
            fail("🚨 Аварийный крах монолитного коммита очистки хранилища СУБД!", t);
        }

        // =========================================================================
        // ФАЗА 4: КОНТРОЛЬНЫЙ ВЫСТРЕЛ — ПРОВЕРКА ПОЛНОЙ ПУСТОТЫ
        // =========================================================================
        log.info("=== ФАЗА 4: КОНТРОЛЬНАЯ ПРОВЕРКА ПОЛНОЙ АННИГИЛЯЦИИ СТРУКТУРЫ ===");
        IXdStorageTransaction txCheckEmpty = realStorage.beginTransaction(100L);
        try {
            Collection<ClassPolicyEntity> emptyCheck = realStorage.load(ClassPolicyEntity.class, txCheckEmpty);

            // Жесткий ACID ассерт: в базе не должно остаться ни одной фантомной записи
            assertTrue(emptyCheck.isEmpty(),
                    "Критический дефект ACID! База данных содержит фантомные индексы после пурджа!");

            txCheckEmpty.commit();
            log.info("СУБД абсолютно чиста. Инвариант Б+Дерева и теневых буферов подтвержден на 100%.");
        } catch (Throwable t) {
            txCheckEmpty.rollback();
            throw t;
        }
    }

    public static void deleteDir(File file) {
        File[] contents = file.listFiles();
        if (contents != null) {
            for (File f : contents) {
                deleteDir(f);
            }
        }
        file.delete();
    }
}
