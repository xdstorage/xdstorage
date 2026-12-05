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

package io.github.xdstorage.code;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * JUnit 5 тесты для проверки поведения Dummy-заглушки прокси-компилятора.
 */
public class XdStorageDummySimpleWrapperTest {

    @Test
    public void testDummyWrapper_HappyPathAndEdgeCases() {
        XdStorageDummySimpleWrapper dummy = new XdStorageDummySimpleWrapper();

        // Фиксируем инварианты пустой заглушки СУБД
        assertTrue(XdStorageDummySimpleWrapper.isDummySimpleWrapper());
        assertNull(dummy.getObjectId__());
        assertFalse(dummy.isReference__());

        // Проверяем, что вызовы блокировок на заглушке ничего не делают и не падают с NPE
        assertDoesNotThrow(() -> dummy.lock__());
        assertDoesNotThrow(() -> dummy.unlock__());
        assertDoesNotThrow(() -> dummy.setReference__(true));
    }
}
