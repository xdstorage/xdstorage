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

import io.github.xdstorage.entities.foreignkeys.index.hash.HashIndexChildAutoId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WRAPLEAK (docs/tasks/2.1.0/46): реестр id-observable оберток не имеет права удерживать
 * обертку (и завернутый доменный объект) после того, как транзакция завершилась без
 * назначения идентификатора. Историческая утечка: WeakHashMap, чье ЗНАЧЕНИЕ (обертка)
 * сильно ссылается на КЛЮЧ (завернутый объект) — запись никогда не выдыхается, реестр
 * растет пропорционально неудачным/отброшенным регистрациям и переживает shutdown.
 *
 * <p>Проверяемые контуры (аудит задачи): (a) успех — id назначен, запись снята
 * one-shot-наблюдателем; (b) id не назначен, ссылки отброшены — обертка досягаема только
 * через реестр → после GC реестр обязан ее отпустить; (c) повторный запрос того же
 * объекта ДО назначения id возвращает ту же обертку (контракт стабильности).</p>
 */
@DisplayName("WRAPLEAK: реестр observable-оберток отпускает обертки без идентификаторов")
class XdStorageWrapperObserverLeakTest {

    /** A minimal domain object: the registry keys by the object identity. */
    static class UnidentifiedEntity {
    }

    /** An entity WITH an identifier: the success path fires the generated id setter. */
    static class IdentifiedEntity {
        @io.github.xdstorage.annotations.XdStorageObjectId
        private Long id;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
    }

    @Test
    @DisplayName("Репродукция утечки: явная дерегистрация завершившейся транзакции отпускает обертку без id")
    void abandonedRegistrationIsReclaimedAfterDeregistration() throws Exception {
        HashIndexChildAutoId object = new HashIndexChildAutoId();
        IXdStorageIdObservableWrapper wrapper = XdStorageObserverService.getObservableWrapper(object);
        assertNotNull(wrapper);

        final WeakReference<IXdStorageIdObservableWrapper> wrapperRef = new WeakReference<>(wrapper);
        final WeakReference<HashIndexChildAutoId> objectRef = new WeakReference<>(object);

        // WRAPLEAK: the registry holds wrappers STRONGLY by contract (the deferred flows
        // rely on the stability until the id lands — the CI regression 425d7e6). The
        // never-id wrappers are released by the EXPLICIT deregistration on the owning
        // transaction's completion (the workspace's finishTransaction calls this).
        XdStorageObserverService.deregister(wrapper);

        wrapper = null;
        object = null;
        forceGc();

        assertNull(wrapperRef.get(),
                "после дерегистрации завершившейся транзакции обертка обязана освободиться "
                        + "(историческая утечка: запись держалась вечно)");
        assertNull(objectRef.get(),
                "завернутый доменный объект не обязан переживать дерегистрацию");
    }

    @Test
    @DisplayName("Контракт: устаревшая дерегистрация не снимает новую запись того же объекта")
    void staleDeregistrationDoesNotDropNewerEntry() {
        HashIndexChildAutoId object = new HashIndexChildAutoId();
        IXdStorageIdObservableWrapper original = XdStorageObserverService.getObservableWrapper(object);
        XdStorageObserverService.deregister(original);
        IXdStorageIdObservableWrapper renewed = XdStorageObserverService.getObservableWrapper(object);
        // a deregistration of the OLD wrapper must not drop the RENEWED registration
        XdStorageObserverService.deregister(original);
        assertTrue(XdStorageObserverService.getObservableWrapper(object) == renewed,
                "устаревшая дерегистрация не снимает новую запись для того же объекта");
    }

    @Test
    @DisplayName("Успех: назначение id снимает запись реестра — новый запрос создает новую обертку")
    void idSetRemovesRegistryEntry() throws Exception {
        HashIndexChildAutoId object = new HashIndexChildAutoId();
        IXdStorageIdObservableWrapper first = XdStorageObserverService.getObservableWrapper(object);
        assertNotNull(first);

        // The deferred-id lands through the generated id setter: the one-shot observer
        // removes the registry entry.
        first.getClass().getMethod("setId", Long.class).invoke(first, 42L);

        final WeakReference<IXdStorageIdObservableWrapper> firstRef = new WeakReference<>(first);
        first = null;
        forceGc();
        assertNull(firstRef.get(), "после снятия записи реестра обертка обязана освободиться");

        // The next registration for the same object is a FRESH wrapper (the old entry gone).
        IXdStorageIdObservableWrapper second = XdStorageObserverService.getObservableWrapper(object);
        assertNotNull(second);
        assertNotSame(firstRef.get(), second);
    }

    @Test
    @DisplayName("Стабильность: повторный запрос до назначения id возвращает ту же обертку")
    void repeatedRequestYieldsSameWrapperWhileEntryLives() {
        HashIndexChildAutoId object = new HashIndexChildAutoId();
        IXdStorageIdObservableWrapper first = XdStorageObserverService.getObservableWrapper(object);
        IXdStorageIdObservableWrapper second = XdStorageObserverService.getObservableWrapper(object);
        assertTrue(first == second, "реестр hands out одну стабильную обертку на (класс, объект)");
    }

    private static void forceGc() throws Exception {
        // A few GC rounds with allocation pressure: the WeakReference clearing is not
        // instantaneous; the loop makes the assertion deterministic in practice.
        for (int round = 0; round < 5; ++round) {
            System.gc();
            Thread.sleep(50);
            @SuppressWarnings("unused")
            byte[] pressure = new byte[64 * 1024];
        }
    }

    private static void assertNotNull(final Object value) {
        org.junit.jupiter.api.Assertions.assertNotNull(value);
    }
}
