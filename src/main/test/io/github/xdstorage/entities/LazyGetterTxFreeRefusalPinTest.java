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

package io.github.xdstorage.entities;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.exceptions.XdStorageRuntimeException;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Пин APPASKS A-1 (docs/tasks/2.3.0/12): ленивый геттер
 * ({@code @XdStorageLoadByGetMethod}) сгенерированной обёртки ВНЕ транзакции
 * отказывает ГРОМКО, с именем причины.
 *
 * <p>До фикса падение было внутренним NPE — «Cannot invoke
 * IXdStorageTransaction.markRollbackOnly(...) because "&lt;local1&gt;" is null»:
 * ветка {@code catch (Throwable)} сгенерированного ленивого геттера звала
 * {@code transaction.markRollbackOnly(...)} на null-транзакции, маскируя
 * настоящую причину (чтение вне транзакции) внутренней ошибкой генерированного
 * кода. Поймано живьём на примере solar-system
 * ({@code Planet_…SimpleWrapper.getStar}).</p>
 */
@DisplayName("A-1: the tx-free lazy getter refuses loudly, the in-tx null reference stays null")
public class LazyGetterTxFreeRefusalPinTest {

    @TempDir
    Path temp;

    private IXdFileStorage open() {
        return XdStorageProvider.newOrGetFileStorage("lazy-tx-pin-" + System.nanoTime(),
                temp.resolve("db").toString(), XdStorageConfig.builder().build());
    }

    @Test
    @DisplayName("вне транзакции ленивый геттер бросает именованный отказ (не NPE)")
    public void txFreeLazyGetterRefusesWithTheNamedMessage() throws Exception {
        final IXdFileStorage storage = open();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final XdPlanet planet = new XdPlanet();
            planet.setName("p-1");
            storage.save(planet, tx); // the DATABASE_GENERATOR assigns the id per saved record
            final XdStarSystem system = new XdStarSystem();
            system.setId("sys-1");
            system.setNewName("Pin");
            system.addPlanet(planet);
            storage.save(system, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }

        // A FRESH instance: the wrappers are born lazy. Load in a transaction, commit,
        // then read the lazy field on the KEPT wrapper — the live-caught solar-system
        // shape (the wrapper survives the commit, the caller reads the lazy field after)
        final IXdFileStorage reopened = open();
        try {
            final IXdStorageTransaction readTx = reopened.beginTransaction(60_000L);
            final XdStarSystem loaded;
            try {
                loaded = reopened.load(XdStarSystem.class, "sys-1", readTx);
                assertNotNull(loaded);
            } finally {
                reopened.commitTransaction(readTx);
            }

            Throwable thrown = null;
            try {
                loaded.getPlanets();
            } catch (final Throwable failure) {
                thrown = failure;
            }
            assertNotNull(thrown, "the tx-free lazy read must refuse");
            final XdStorageRuntimeException loud = (XdStorageRuntimeException) thrown;
            assertTrue(loud.getMessage().contains("transaction"),
                    "the refusal must name the transaction requirement: " + loud.getMessage());
            assertTrue(loud.getMessage().contains("lazy"),
                    "the refusal must name the lazy field read: " + loud.getMessage());
            // the cast above IS the NPE check: a bare NullPointerException (the pre-fix
            // mask) would fail it with ClassCastException before these asserts
        } finally {
            reopened.shutdown();
        }
    }

    @Test
    @DisplayName("в транзакции ленивый геттер на null-ссылке возвращает null чисто")
    public void inTransactionNullLazyReferenceReturnsNullCleanly() throws Exception {
        final IXdFileStorage storage = open();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final XdStarSystem system = new XdStarSystem();
            system.setId("sys-2");
            system.setNewName("Empty");
            // planets = null — ленивому загрузчику нечего читать
            storage.save(system, tx);
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction(60_000L);
            try {
                final XdStarSystem loaded = storage.load(XdStarSystem.class, "sys-2", readTx);
                assertNotNull(loaded);
                assertNull(loaded.getPlanets(),
                        "a null lazy reference reads as null inside a transaction — pinned so the "
                                + "loudness fix never turns it into a refusal");
                storage.commitTransaction(readTx);
            } catch (final Exception readFailure) {
                storage.rollbackTransaction(readTx);
                throw readFailure;
            }
        } finally {
            storage.shutdown();
        }
    }
}
