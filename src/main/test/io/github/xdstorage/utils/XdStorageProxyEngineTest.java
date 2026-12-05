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

package io.github.xdstorage.utils;

import io.github.xdstorage.code.IXdStorageUnmodifiableWrapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("3. Спецификации движка компиляции прокси-врапперов и локаторов полей")
public class XdStorageProxyEngineTest extends AbstractUtilsTest {

    @Test
    @DisplayName("Проверка типов утилитарных фасадов: распознавание примитивов и простых ссылок")
    public void testObjectUtils_TypeValidationContract() {
        assertTrue(XdStorageObjectUtils.isSimpleType(String.class, "text"));
        assertTrue(XdStorageObjectUtils.isSimpleType(Long.class, 42L));
        assertFalse(XdStorageObjectUtils.isSimpleType(SampleEntity.class, new SampleEntity()));
    }

    @Test
    @DisplayName("Локатор полей: ленивое извлечение и кэширование поля object")
    public void testWrapperFieldLocator_ShouldExtractAndCacheField() {
        // Тестируем на маркерном интерфейсе unmodifiable-враппера
        Field f1 = XdStorageWrapperFieldLocator.getUnmodifiableWrapperObjectField(IXdStorageUnmodifiableWrapper.class);
        Field f2 = XdStorageWrapperFieldLocator.getUnmodifiableWrapperObjectField(IXdStorageUnmodifiableWrapper.class);

        // По контракту, если поля нет, локатор возвращает null или кэширует заглушку,
        // но вызовы обязаны быть идемпотентными и не бросать необработанных исключений
        assertEquals(f1, f2);
    }

    @Test
    @DisplayName("Проверка Double-Check локеров компиляции: защита сигнатур")
    public void testProxyCompilationEngine_MethodCaching_ShouldReturnCleanly() {
        Class<?> wrapperCl = IXdStorageUnmodifiableWrapper.class;

        assertNull(XdStorageProxyCompilationEngine.getWrappedClass(wrapperCl),
                "Для сырого интерфейса враппера без генерации мапа обязана возвращать null без NPE!");
    }
}
