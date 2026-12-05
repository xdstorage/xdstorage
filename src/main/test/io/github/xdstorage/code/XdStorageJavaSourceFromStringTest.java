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
import javax.tools.JavaFileObject;
import java.net.URI;
import static org.junit.jupiter.api.Assertions.*;

/**
 * JUnit 5 тесты для проверки базовых и граничных условий класса XdStorageJavaSourceFromString.
 */
public class XdStorageJavaSourceFromStringTest {

    // === 1. ОБЫЧНЫЕ ТЕСТЫ (Счастливый путь) ===

    @Test
    public void testSourceCreation_HappyPath_ShouldStoreCodeAndName() {
        String className = "io.github.xdstorage.code.GeneratedTestClass";
        String sampleCode = "package io.github.xdstorage.code; public class GeneratedTestClass {}";

        XdStorageJavaSourceFromString source = new XdStorageJavaSourceFromString(className, sampleCode);

        // Проверяем инварианты виртуального Java-файла в памяти
        assertEquals(className, source.getName());
        assertEquals(sampleCode, source.getCharContent(true));
        assertEquals(JavaFileObject.Kind.SOURCE, source.getKind());

        // Проверяем корректность генерации URI для компилятора javac
        URI uri = source.toUri();
        assertNotNull(uri);
        assertTrue(uri.toString().contains("io/github/xdstorage/code/GeneratedTestClass"));
    }

    // === 2. ТЕСТЫ НА ГРАНИЧНЫЕ УСЛОВИЯ ===

    @Test
    public void testSource_WithNullOrEmptyCode_ShouldHandleSafely() {
        // Граничное условие: Передача пустого содержимого (например, при сбое генератора)
        XdStorageJavaSourceFromString source = new XdStorageJavaSourceFromString("EmptyClass", "");

        assertEquals("EmptyClass", source.getName());
        assertEquals("", source.getCharContent(false));
    }
}
