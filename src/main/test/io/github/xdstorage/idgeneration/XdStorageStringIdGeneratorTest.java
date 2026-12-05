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

package io.github.xdstorage.idgeneration;

import io.github.xdstorage.IXdStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * JUnit 5 тесты для проверки базовых и граничных условий класса XdStorageStringIdGenerator.
 */
public class XdStorageStringIdGeneratorTest {

    @Test
    public void testGenerate_HappyPath_ShouldReturnValidUniqueUuidStrings() {
        XdStorageStringIdGenerator generator = new XdStorageStringIdGenerator();
        IXdStorage mockStorage = mock(IXdStorage.class);
        IXdStorageTransaction mockTx = mock(IXdStorageTransaction.class);

        // Генерируем два последовательных идентификатора
        Object id1 = generator.generate(String.class, mockStorage, mockTx);
        Object id2 = generator.generate(String.class, mockStorage, mockTx);

        assertNotNull(id1);
        assertNotNull(id2);
        assertTrue(id1 instanceof String);

        // Проверяем инвариант уникальности UUID и соответствие формату
        assertNotEquals(id1, id2);
        assertEquals(36, ((String) id1).length()); // Длина стандартного UUID строки
    }

    @Test
    public void testGenerate_WithNullArguments_ShouldStillWorkSafely() {
        XdStorageStringIdGenerator generator = new XdStorageStringIdGenerator();

        // Граничное условие: Так как генератор UUID является чистым Stateless,
        // передача null-параметров не должна приводить к сбоям рант-тайма
        assertDoesNotThrow(() -> {
            Object id = generator.generate(null, null, null);
            assertNotNull(id);
        });
    }
}
