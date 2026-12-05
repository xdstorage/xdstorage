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

package io.github.xdstorage.serialization.yaml;

import io.github.xdstorage.helpers.IXdStorageSimpleTypeHelper;
import io.github.xdstorage.helpers.XdStorageDefaultSimpleTypeHelper;
import io.github.xdstorage.idgeneration.IXdStorageIdGenerator;
import io.github.xdstorage.services.XdStorageServicesLocator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@DisplayName("Юнит-тесты: Тотально типизированный маршаллер контейнеров YAML (Коллекции и Мапы)")
public class XdStorageYamlBlockContainersWriterTest {

    private XdStorageServicesLocator mockLocator;
    private IXdStorageSimpleTypeHelper simpleTypeHelper;
    private IXdStorageIdGenerator mockIdGenerator;

    @BeforeEach
    public void setUp() {
        mockLocator = mock(XdStorageServicesLocator.class);
        simpleTypeHelper = new XdStorageDefaultSimpleTypeHelper();
        mockIdGenerator = mock(IXdStorageIdGenerator.class);
    }

    @Test
    @DisplayName("Кейс 1: Маршаллинг коллекций — Сериализация списков в структуру - item: type/value с null ячейками")
    public void testWriteCollection_MixedElements_ShouldFormatStrictItemsList() throws Exception {
        StringWriter writer = new StringWriter();
        XdStorageYamlEmitter emitter = new XdStorageYamlEmitter(writer);

        List<Object> list = new ArrayList<>();
        list.add("Mars");
        list.add(null);

        XdStorageYamlBlockContainersWriter.writeCollection(
                "planets", ArrayList.class, list, emitter, mockLocator, simpleTypeHelper, mockIdGenerator
        );

        String result = writer.toString();

        assertTrue(result.contains("planets:"));
        assertTrue(result.contains("class: 'java.util.ArrayList'"));

        // Верифицируем строгие объектные ячейки списка
        assertTrue(result.contains("- item:"));
        assertTrue(result.contains("type: 'java.lang.String'"));
        assertTrue(result.contains("value: 'Mars'"));

        // Верифицируем каноничный полиморфный маркер для null-элемента
        assertTrue(result.contains("type: 'null'"));
        assertTrue(result.contains("value: null"));
    }

    @Test
    @DisplayName("Кейс 2: Маршаллинг мап — Проверка генерации чистых структур entry -> key/value -> type/value")
    public void testWriteMap_StandardHashMap_ShouldGenerateStrictObjects() throws Exception {
        StringWriter writer = new StringWriter();
        XdStorageYamlEmitter emitter = new XdStorageYamlEmitter(writer);

        Map<String, String> map = new HashMap<>();
        map.put("sector", "Sector-7G");

        XdStorageYamlBlockContainersWriter.writeMap(
                "metadata", HashMap.class, map, emitter, mockLocator, simpleTypeHelper, mockIdGenerator
        );

        String result = writer.toString();

        assertTrue(result.contains("metadata:"));
        assertTrue(result.contains("class: 'java.util.HashMap'"));
        assertTrue(result.contains("- entry:"));

        // Проверяем, что узел key имеет строгое разделение на тип и значение
        assertTrue(result.contains("key:"));
        assertTrue(result.contains("type: 'java.lang.String'"));
        assertTrue(result.contains("value: 'sector'"));

        // Проверяем то же самое для узла value
        assertTrue(result.contains("value:"));
        assertTrue(result.contains("type: 'java.lang.String'"));
        assertTrue(result.contains("value: 'Sector-7G'"));
    }
}
