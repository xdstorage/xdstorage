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

package io.github.xdstorage.trustbdy;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.entities.XdUniverse;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TRUSTBDY (docs/tasks/2.2.0/37): THE TRUST-BOUNDARY PINS. Class names are read FROM
 * the data files and instantiated reflectively — opening a folder created by another
 * application instantiates attacker-named classes. The gate: the entity resolution
 * resolves the REGISTERED classes only (the loud refusal naming the class, the task-02
 * posture); the escape hatch = the allowForeignClasses config / the registry flag.
 *
 * <p>Red-before proven 2026-12-03: on the pre-gate tree the crafted folder RESOLVED and
 * INSTANTIATED the foreign class silently (no trust refusal — the read proceeded into
 * the field walk and failed deep with an unrelated error, or read a foreign-typed
 * object); no refusal named the class.</p>
 */
@DisplayName("TRUSTBDY: незарегистрированный класс из файла данных = громкий отказ с именем")
public class XdStorageTrustBoundaryPinTest {

    @TempDir
    Path folder;

    /** Crafts a storage whose record's CLASS token names a class that EXISTS on the
     * classpath but is NEVER registered as an entity (java.lang.StringBuilder — the
     * public no-arg ctor, harmless, not a simple type). */
    private Path craftForeignFolder() throws Exception {
        final Path db = folder.resolve("db");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("tb-craft-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final XdUniverse universe = new XdUniverse();
            universe.setId("u-tb");
            storage.save(universe, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        // THE INJECTION: the fragment's class token -> the foreign class
        final Path fragment = db.resolve("data").resolve("XdUniverse").resolve("XdUniverse-u-tb.yaml");
        final String original = new String(Files.readAllBytes(fragment), StandardCharsets.UTF_8);
        final String injected = original.replace("io.github.xdstorage.entities.XdUniverse",
                "java.lang.StringBuilder");
        Files.write(fragment, injected.getBytes(StandardCharsets.UTF_8));
        return db;
    }

    @Test
    @DisplayName("чужой класс в файле: открытие = громкий отказ, называющий класс (red-before: читался молча)")
    public void foreignClassInDataFile_TheOpenRefusesLoudly_NamingTheClass() throws Exception {
        final Path db = craftForeignFolder();
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("tb-open-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Exception failure = assertThrows(Exception.class,
                    () -> storage.load(XdUniverse.class, "u-tb", tx),
                    "the unregistered foreign class must refuse the read");
            final String message = String.valueOf(failure.getMessage()) + stackOf(failure);
            assertTrue(message.contains("TRUST BOUNDARY"),
                    "the refusal must name the trust boundary: " + message);
            assertTrue(message.contains("java.lang.StringBuilder"),
                    "the refusal must NAME the offending class: " + message);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("отказ не замаскирован: вызывающий видит TRUST BOUNDARY сверху, а не damage-формулировку")
    public void foreignClassInDataFile_TheRefusalIsNotMaskedAsDamage() throws Exception {
        final Path db = craftForeignFolder();
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("tb-loud-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Exception failure = assertThrows(Exception.class,
                    () -> storage.load(XdUniverse.class, "u-tb", tx));
            // RED-BEFORE (2026-12-03, main 5a52efd): the top-level message was "resource ...
            // has an unreadable base file and its commit journal carries no recoverable
            // records" - the resource layer treated the security decision as a torn base,
            // logged the "recovering from the commit journal" WARN and buried the refusal
            // two causes deep, while verify() called the same folder OK.
            final String top = String.valueOf(failure.getMessage());
            assertTrue(top.contains("TRUST BOUNDARY") && top.contains("java.lang.StringBuilder"),
                    "the refusal must be the message the caller sees: " + top);
            assertTrue(!top.contains("unreadable base file") && !top.contains("error by reading resource"),
                    "a security decision is not damage: no torn-base wording at the top: " + top);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("opt-out: allowForeignClasses=true — та же папка читается (осознанный чужой-folder flow)")
    public void foreignClassesAllowed_TheSameFolderReadsWithoutTheRefusal() throws Exception {
        final Path db = craftForeignFolder();
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("tb-opt-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML,
                io.github.xdstorage.XdStorageConfig.builder().allowForeignClasses(true).build());
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            // the read proceeds PAST the trust gate (what happens next is the foreign
            // class's own field-walk behavior — not our contract); the assertion = no
            // TRUST BOUNDARY refusal fired
            try {
                storage.load(XdUniverse.class, "u-tb", tx);
            } catch (final Exception readFailure) {
                final String message = String.valueOf(readFailure.getMessage()) + stackOf(readFailure);
                assertTrue(!message.contains("TRUST BOUNDARY"),
                        "the opt-out must suppress the trust refusal (the read failed on its"
                                + " own merits instead): " + message);
            }
        } finally {
            storage.shutdown();
        }
    }

    private static String stackOf(final Throwable t) {
        final StringBuilder out = new StringBuilder();
        for (Throwable c = t; c != null; c = c.getCause()) {
            out.append(" | ").append(c.getMessage());
        }
        return out.toString();
    }
}
