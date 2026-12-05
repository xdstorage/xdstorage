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

package io.github.xdstorage.factories;

import io.github.xdstorage.IXdStorage;
import io.github.xdstorage.code.IXdStorageSimpleWrapper;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.transaction.XdStorageTransaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * JUnit 5 тесты для проверки базовых и граничных условий класса XdStorageDefaultReferenceProvider.
 */
public class XdStorageDefaultReferenceProviderTest {

    private IXdStorage mockStorage;
    private IXdStorageTransaction mockTx;
    private XdStorageDefaultReferenceProvider referenceProvider;

    @BeforeEach
    public void setUp() {
        mockStorage = mock(IXdStorage.class);
        mockTx = mock(IXdStorageTransaction.class);

        // Настраиваем дефолтный возврат ID транзакции для кэша
        when(mockTx.getTransactionId()).thenReturn("tx_test_123");

        referenceProvider = new XdStorageDefaultReferenceProvider(mockStorage);
    }

    // === 1. ОБЫЧНЫЕ ТЕСТЫ (Счастливый путь) ===

    @Test
    public void testGetReference_WhenCacheIsEmpty_ShouldReturnNullSafely() {
        // Проверяем, что при отсутствии данных в кэше метод не падает с NPE, а возвращает null
        IXdStorageSimpleWrapper ref = referenceProvider.getReference(String.class, "id_01", mockTx);
        assertNull(ref);
    }

    @Test
    public void testRelease_HappyPath_ShouldClearTransactionCache() {
        XdStorageTransaction mockRealTx = mock(XdStorageTransaction.class);
        when(mockRealTx.getTransactionId()).thenReturn("tx_test_123");

        // Вызов очистки кэша не должен приводить к исключениям
        assertDoesNotThrow(() -> referenceProvider.release(mockRealTx));

        IXdStorageSimpleWrapper ref = referenceProvider.getReference(String.class, "id_01", mockTx);
        assertNull(ref);
    }

    // === 2. ТЕСТЫ НА ГРАНИЧНЫЕ УСЛОВИЯ ===

    @Test
    public void testGetReference_WithNullArgs_ShouldThrowNullPointerException() {
        // Граничное условие: передача null вместо транзакции
        assertThrows(NullPointerException.class, () -> {
            referenceProvider.getReference(String.class, "id_01", null);
        });
    }
}
