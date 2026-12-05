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

package io.github.xdstorage.index.hash;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * JUnit 5 тесты для проверки JavaBean контрактов класса XdStorageHashIndexRecord.
 */
public class XdStorageHashIndexRecordTest {

    @Test
    public void testConstructorAndGetters_HappyPath() {
        // Проверяем конструктор с аргументами и геттеры
        XdStorageHashIndexRecord record = new XdStorageHashIndexRecord("object_uuid", "file_partition_01");

        assertEquals("object_uuid", record.getObjectId());
        assertEquals("file_partition_01", record.getResourceId());
    }

    @Test
    public void testSetters_HappyPath() {
        XdStorageHashIndexRecord record = new XdStorageHashIndexRecord();

        record.setObjectId("custom_obj");
        record.setResourceId("custom_res");

        assertEquals("custom_obj", record.getObjectId());
        assertEquals("custom_res", record.getResourceId());
    }

    @Test
    public void testRecord_WithNullFields_ShouldHandleSafely() {
        // Граничное условие: Дефолтный пустой конструктор не должен приводить к исключениям
        XdStorageHashIndexRecord record = new XdStorageHashIndexRecord();

        assertNull(record.getObjectId());
        assertNull(record.getResourceId());
    }
}
