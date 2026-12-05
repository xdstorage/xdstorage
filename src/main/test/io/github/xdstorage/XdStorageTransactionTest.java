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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@DisplayName("1. Спецификации транзакционного контура и триггеров XdStorage")
public class XdStorageTransactionTest extends AbstractXdStorageTest {

    @BeforeEach
    public void localSetUp() throws Exception {
        // Повторно инициализируем базовый класс для изоляции стейта
        baseSetUp();
    }

    @Test
    @DisplayName("Метод beginTransaction() обязан делегировать вызовы в TransactionsManager")
    public void testTransaction_Begin_ShouldForwardToManager() {
        storage.beginTransaction();
        verify(mockTxManager, times(1)).beginTransaction(
                XdStorageConfig.defaults().getDefaultTransactionTimeoutMillis());

        storage.beginTransaction(100L);
        verify(mockTxManager, times(1)).beginTransaction(100L);
    }

    @Test
    @DisplayName("Методы commit/rollback обязаны падать при передаче null транзакции (unchecked-корзина, EXSURF 78)")
    public void testTransaction_CommitRollback_WithNull_ShouldThrowIllegalArgumentException() {
        // EXSURF 78: the commit/rollback null-tx guards = the UNCHECKED bucket
        assertThrows(io.github.xdstorage.exceptions.XdStorageRuntimeException.class,
                () -> storage.commitTransaction(null));
        assertThrows(io.github.xdstorage.exceptions.XdStorageRuntimeException.class,
                () -> storage.rollbackTransaction(null));
    }

    @Test
    @DisplayName("Метод commitTransaction() обязан транслировать вызов фиксации сессии")
    public void testTransaction_Commit_HappyPath_ShouldInvokeManager() throws Exception {
        storage.commitTransaction(mockTx);
        verify(mockTxManager, times(1)).commitTransaction(mockTx);
    }

    @Test
    @DisplayName("Метод registerTrigger() обязан бесшовно прокидывать триггеры в менеджер")
    public void testTriggers_Registration_ShouldForwardToTriggersManager() {
        io.github.xdstorage.trigger.IXdStorageTrigger<Object> mockTrigger = mock(io.github.xdstorage.trigger
                .IXdStorageTrigger.class);
        storage.registerTrigger(mockTrigger);
        verify(mockTriggersManager, times(1)).registerTrigger(mockTrigger);
    }
}
