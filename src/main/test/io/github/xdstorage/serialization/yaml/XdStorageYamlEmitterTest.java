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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Юнит-тест: Проверка конечного автомата YAML-эмиттера СУБД")
public class XdStorageYamlEmitterTest {

    @Test
    @DisplayName("Проверка геометрии отступов: тест тотально типизированной каскадной вложенности полей СУБД")
    public void testEmitter_CascadeBlocks_ShouldGenerateCorrectTabulations() throws Exception {
        StringWriter stringWriter = new StringWriter();
        XdStorageYamlEmitter emitter = new XdStorageYamlEmitter(stringWriter);

        // Симулируем генерацию нового строгого объектного формата СУБД
        emitter.openBlock("objects");
        emitter.openBlock("- object");

        emitter.writeKey("class");
        emitter.writeScalar("'io.github.xdstorage.entities.XdGalaxy'");

        emitter.openBlock("fields");
        emitter.openBlock("- field");

        emitter.writeKey("name");
        emitter.writeScalar("'id'");
        emitter.writeKey("type");
        emitter.writeScalar("'java.lang.String'");
        emitter.writeKey("value");
        emitter.writeScalar("'galaxy-001'");

        emitter.closeBlock(); // Закрываем "- field" для id

        emitter.openBlock("- field");
        emitter.writeKey("name");
        emitter.writeScalar("'hole'");
        emitter.writeKey("type");
        emitter.writeScalar("'io.github.xdstorage.entities.XdBlackHole'");

        emitter.openBlock("value");
        emitter.openBlock("object");
        emitter.writeKey("class");
        emitter.writeScalar("'io.github.xdstorage.entities.XdBlackHole'");

        // Закрываем каскад вложенности Кнута обратно до корня
        emitter.closeBlock(); // object
        emitter.closeBlock(); // value
        emitter.closeBlock(); // - field для hole

        emitter.closeBlock(); // fields
        emitter.closeBlock(); // - object
        emitter.closeBlock(); // objects

        // CANYAML: ожидаем канонический YAML — пробелы (2 на ярус), LF, одинарные кавычки
        String expectedYaml =
                "objects:\n" +
                        "  - object:\n" +
                        "    class: 'io.github.xdstorage.entities.XdGalaxy'\n" +
                        "    fields:\n" +
                        "      - field:\n" +
                        "        name: 'id'\n" +
                        "        type: 'java.lang.String'\n" +
                        "        value: 'galaxy-001'\n" +
                        "      - field:\n" +
                        "        name: 'hole'\n" +
                        "        type: 'io.github.xdstorage.entities.XdBlackHole'\n" +
                        "        value:\n" +
                        "          object:\n" +
                        "            class: 'io.github.xdstorage.entities.XdBlackHole'\n";

        assertEquals(expectedYaml, stringWriter.toString(),
                "🚨 Конечный автомат нарушил контракт канонических отступов (CANYAML)!");
    }

    @Test
    @DisplayName("Fail-Safe защита: вызовы closeBlock не должны уводить автомат в отрицательные отступы")
    public void testEmitter_NegativeLevelGuard_ShouldStayAtZero() throws Exception {
        StringWriter stringWriter = new StringWriter();
        XdStorageYamlEmitter emitter = new XdStorageYamlEmitter(stringWriter);

        emitter.closeBlock();
        emitter.closeBlock();

        emitter.writeKey("rootKey");
        emitter.writeScalar("100");

        assertEquals("rootKey: 100\n", stringWriter.toString());
    }
}
