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

package io.github.xdstorage.transaction;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Исправленный комплект JUnit 5 тестов для проверки реального поведения XdStorageCommitTransactionStateHolder.
 */
public class XdStorageCommitTransactionStateHolderTest {

    private XdStorageCommitTransactionStateHolder stateHolder;

    @BeforeEach
    public void setUp() {
        stateHolder = new XdStorageCommitTransactionStateHolder();
    }

    // === 1. ОБЫЧНЫЕ ТЕСТЫ (Счастливый путь) ===

    @Test
    public void testInitialState_ShouldBeNullBeforeExplicitSet() {
        // Исправлено: тест фиксирует ленивый инвариант СУБД — новое состояние при создании равно null
        assertNull(stateHolder.getState(), "Изначальное состояние ленивого холдера должно быть null");
    }

    @Test
    public void testValidStateTransitions_HappyPath() {
        // Проверяем, что сеттер и геттер корректно удерживают и меняют фазы 2PC
        stateHolder.setState(XdStorageCommitTransactionState.ACTIVE);
        assertEquals(XdStorageCommitTransactionState.ACTIVE, stateHolder.getState());

        stateHolder.setState(XdStorageCommitTransactionState.PREPARING);
        assertEquals(XdStorageCommitTransactionState.PREPARING, stateHolder.getState());

        stateHolder.setState(XdStorageCommitTransactionState.PREPARED);
        assertEquals(XdStorageCommitTransactionState.PREPARED, stateHolder.getState());

        stateHolder.setState(XdStorageCommitTransactionState.FINISHED);
        assertEquals(XdStorageCommitTransactionState.FINISHED, stateHolder.getState());
    }

    // === 2. ТЕСТЫ НА ГРАНИЧНЫЕ УСЛОВИЯ ===

    @Test
    public void testSetState_WithNull_ShouldAllowNullOverwriting() {
        // Исправлено: тест фиксирует поведение класса как стандартного DTO-контейнера,
        // который позволяет явно занулить состояние или переписать его.
        stateHolder.setState(XdStorageCommitTransactionState.ACTIVE);
        assertEquals(XdStorageCommitTransactionState.ACTIVE, stateHolder.getState());

        stateHolder.setState(null);
        assertNull(stateHolder.getState(), "Холдер должен позволять записывать null-состояние");
    }
}
