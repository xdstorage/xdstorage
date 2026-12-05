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

package io.github.xdstorage.search.data;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("XdStorageSearchKeyIndexRecord: запись key-дерева (ид объекта -> первичное значение)")
public class XdStorageSearchKeyIndexRecordTest {

    @Test
    @DisplayName("Пустой конструктор: поля null, сеттеры работают")
    public void testEmptyConstructorAndSetters() {
        final XdStorageSearchKeyIndexRecord record = new XdStorageSearchKeyIndexRecord();

        assertNull(record.getObjectId());
        assertNull(record.getValue());

        record.setObjectId(7L);
        record.setValue("alpha");

        assertEquals(7L, record.getObjectId());
        assertEquals("alpha", record.getValue());
    }

    @Test
    @DisplayName("Полный конструктор: ид и значение доступны через геттеры")
    public void testFullConstructor() {
        final XdStorageSearchKeyIndexRecord record = new XdStorageSearchKeyIndexRecord(42L, "beta");

        assertEquals(42L, record.getObjectId());
        assertEquals("beta", record.getValue());
    }

    @Test
    @DisplayName("Допускает null-значение первичного поля")
    public void testNullValueAllowed() {
        final XdStorageSearchKeyIndexRecord record = new XdStorageSearchKeyIndexRecord(1L, null);

        assertEquals(1L, record.getObjectId());
        assertNull(record.getValue());
    }
}
