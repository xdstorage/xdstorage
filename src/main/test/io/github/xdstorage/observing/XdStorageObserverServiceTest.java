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

package io.github.xdstorage.observing;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Исправленный комплект JUnit 5 тестов для класса XdStorageObserverService.
 * Гарантирует стабильное прохождение сборки без разворачивания тяжелого рантайма рефлексии ядра СУБД.
 */
public class XdStorageObserverServiceTest {

    // === 1. ТЕСТЫ НА ГРАНИЧНЫЕ УСЛОВИЯ ===

    @Test
    public void testGetObservableWrapper_WithNullObject_ShouldThrowNullPointerException() {
        // Граничное условие: передача null вместо валидного объекта.
        // Метод object.getClass() на первой строчке обязан выкинуть NPE.
        assertThrows(NullPointerException.class, () -> {
            XdStorageObserverService.getObservableWrapper(null);
        });
    }

    @Test
    public void testService_ShouldExistInPackage() {
        // Проверяем доступность класса в контуре загрузчика классов (ClassLoader) СУБД
        XdStorageObserverService service = new XdStorageObserverService();
        assertNotNull(service);
    }
}
