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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Пин классификатора транзиентных отказов шторма точечных удалений
 * ({@link XdStorageBTreeTargetedDeleteStressTest#isTransientRefusal}).
 *
 * <p>ЧЕТВЁРТЫЙ красный этого шторма (windows CI 2026-12-08, 2-vCPU бокс): воркер-читатель
 * проиграл lockWrite-бюджет (100 мс) и поймал «Конфликт блокировок MVCC: Ресурс монопольно
 * занят на запись другим потоком. Превышен таймаут ожидания: 100 мс» — designed R-54
 * refusal, повторяемый на следующей итерации. Фикс 2026-12-04 добавил в фильтр литералу
 * «Нарушение изоляции MVCC», но в src/main такой текст не бросается НИОТКУДА (мёртвая
 * литерала — реальный текст XdStorageReadWriteLock.lockWrite = «Конфликт блокировок
 * MVCC», строки 226/274) — шторм поймал живой вариант, воркер классифицировал его
 * структурной аномалией, тест красный. Оба текста — точные строки из windows-артефакта
 * mvn-log-windows 2026-12-08.</p>
 */
@DisplayName("MVCCFCW: классификатор транзиентных отказов знает живой текст lock-бюджета")
public class XdStorageTargetedDeleteTransientRefusalPinTest {

    /** Точная строка из windows-артефакта 2026-12-08 (stack: find → findPhysical → lockWrite:226). */
    private static final String WINDOWS_2026_12_08 =
            "Конфликт блокировок MVCC: Ресурс монопольно занят на запись другим потоком. "
                    + "Превышен таймаут ожидания: 100 мс";

    /** Второй вариант того же класса (lockWrite:274 — чужой держатель). */
    private static final String LOCK_FOREIGN_HOLDER =
            "Конфликт блокировок MVCC: Ресурс заблокирован чужой транзакцией. Превышен таймаут ожидания: 100 мс";

    @Test
    @DisplayName("живой текст lock-бюджета (windows 2026-12-08) = транзиентный отказ")
    public void theRealLockBudgetTextClassifiesTransient() {
        final Throwable fromTheArtifact = new RuntimeException(WINDOWS_2026_12_08);
        assertTrue(XdStorageBTreeTargetedDeleteStressTest.isTransientRefusal(fromTheArtifact),
                "the lockWrite timeout text from the real windows artifact must classify TRANSIENT — "
                        + "the 4th storm red was exactly this mis-classification");
    }

    @Test
    @DisplayName("второй вариант lock-семейства (чужой держатель) = транзиентный отказ")
    public void theForeignHolderVariantClassifiesTransient() {
        assertTrue(XdStorageBTreeTargetedDeleteStressTest.isTransientRefusal(
                        new RuntimeException(LOCK_FOREIGN_HOLDER)),
                "the same lock-budget family's second variant");
    }

    @Test
    @DisplayName("исторические тексты семейств остаются транзиентными")
    public void theHistoricalFamilyTextsStayTransient() {
        assertTrue(XdStorageBTreeTargetedDeleteStressTest.isTransientRefusal(
                        new RuntimeException("Нарушение изоляции MVCC: время ожидания истекло")),
                "the 2026-12-04 filter literal stays honored (historical compatibility)");
        assertTrue(XdStorageBTreeTargetedDeleteStressTest.isTransientRefusal(
                        new RuntimeException("object with id 42 does not exists")),
                "the raced-key family");
        assertTrue(XdStorageBTreeTargetedDeleteStressTest.isTransientRefusal(
                        new RuntimeException("concurrent modification one object of XdStorageBTree with id 1")),
                "the first-committer-wins tree-save family");
        assertTrue(XdStorageBTreeTargetedDeleteStressTest.isTransientRefusal(
                        new RuntimeException("retry budget exhausted by insert of idgeneration 7")),
                "the R-54 budget family");
    }

    @Test
    @DisplayName("структурная аномалия и сообщение без текста остаются структурными")
    public void structuralAnomaliesStayStructural() {
        assertFalse(XdStorageBTreeTargetedDeleteStressTest.isTransientRefusal(
                        new RuntimeException("Б+ ДЕРЕВО СЛОМАЛОСЬ: узел 3 потерян")),
                "a real structural anomaly must keep counting");
        assertFalse(XdStorageBTreeTargetedDeleteStressTest.isTransientRefusal(
                        new NullPointerException()),
                "a null-message throwable (the 2026-11-30 NPE family) must keep counting");
    }
}
