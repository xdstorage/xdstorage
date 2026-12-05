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

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * JUnit 5 тесты для проверки JavaBean инвариантов класса XdStorageIntegerIdCounterRecord.
 */
public class XdStorageIntegerIdCounterRecordTest {

    @Test
    public void testGettersAndSetters_HappyPath() {
        XdStorageIntegerIdCounterRecord record = new XdStorageIntegerIdCounterRecord();

        record.setCl(String.class);
        record.setCounter(500);

        assertEquals(String.class, record.getCl());
        assertEquals(500, record.getCounter());
    }

    @Test
    public void testRecord_WithNullFields_ShouldHandleSafely() {
        XdStorageIntegerIdCounterRecord record = new XdStorageIntegerIdCounterRecord();

        // Граничное условие: Дефолтное состояние JavaBean должно быть пустым без NPE
        assertNull(record.getCl());
        assertNull(record.getCounter());
    }
}
