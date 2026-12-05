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

package io.github.xdstorage.structure.update;

import org.junit.jupiter.api.Test;
import java.util.Date;
import static org.junit.jupiter.api.Assertions.*;

/**
 * JUnit 5 тесты для проверки JavaBean контрактов класса XdStorageUpdateStructureRecord.
 */
public class XdStorageUpdateStructureRecordTest {

    @Test
    public void testGettersAndSetters_HappyPath() {
        XdStorageUpdateStructureRecord record = new XdStorageUpdateStructureRecord();
        Date now = new Date();

        record.setName("migration-v2-add-indexes");
        record.setTime(now);
        record.setResult(XdStorageUpdateStructureResult.SUCCESSFULLY);

        assertEquals("migration-v2-add-indexes", record.getName());
        assertEquals(now, record.getTime());
        assertEquals(XdStorageUpdateStructureResult.SUCCESSFULLY, record.getResult());
    }

    @Test
    public void testRecord_WithNullFields_ShouldHandleSafely() {
        // Граничное условие: Дефолтный пустой контейнер не должен приводить к исключениям
        XdStorageUpdateStructureRecord record = new XdStorageUpdateStructureRecord();

        assertNull(record.getName());
        assertNull(record.getTime());
        assertNull(record.getResult());
    }
}
