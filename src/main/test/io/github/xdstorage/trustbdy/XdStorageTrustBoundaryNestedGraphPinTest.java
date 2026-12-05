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
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tbfixtures.TbNestedGalaxy;
import tbfixtures.TbNestedPlanet;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TRUSTBDY/AGELIFE-57 FINDING #1 (docs/tasks/2.2.0/57): THE NAMED-CLOSURE pins. The
 * trust set was built from the {@code data/}+{@code indexes/} DIRECTORY names (the
 * top-level classes only) plus the structure-record stems — the nested-entity
 * {@code class:} spellings inside a parent's fragment entered NEITHER, so the strict
 * posture (the default) refused the folder's OWN nested classes from any JVM that had
 * not seen them as directories, and the base parse collapsed with the refusal buried
 * as the «unreadable base file» cause.
 *
 * <p>THE FIX: when the application NAMES a class through the public API, the class and
 * the entity types REACHABLE through its persisted fields (the closure) become trusted
 * — the app vouches for its own object graph. The fixtures live in the {@code tbfixtures}
 * package DELIBERATELY: inside {@code io.github.xdstorage.*} every class is engine-owned
 * (always resolvable) and the gate would never fire — the pins would be vacuous. The
 * fixture classes are used by NOTHING else in the suite, so the pins stay deterministic
 * against the JVM-wide trust union. Red-before proven 2026-12-04: the strict reopen
 * refused the nested spelling (the AGELIFE repro hit the identical chain end-to-end).</p>
 */
@DisplayName("TRUSTBDY/57: замыкание именованного класса доверено; гейт на чужое имя стоит")
public class XdStorageTrustBoundaryNestedGraphPinTest {

    @TempDir
    Path folder;

    /** Writes parent + two nested children with the DEFAULT config (no allowance). */
    private Path writeNestedGraph(final String tag) throws Exception {
        final Path db = folder.resolve(tag);
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("tb-nest-w-" + tag + "-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final TbNestedGalaxy galaxy = new TbNestedGalaxy();
            galaxy.setId("ng-1");
            galaxy.setName("nested");
            galaxy.addPlanet(new TbNestedPlanet("ng-1-p-0", "alpha"));
            galaxy.addPlanet(new TbNestedPlanet("ng-1-p-1", "beta"));
            storage.save(galaxy, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        return db;
    }

    @Test
    @DisplayName("строгая поза: переоткрытие читает вложенных БЕЗ ручного объявления (the fix)")
    public void strictFreshOpen_TheNestedGraphServes_WithoutManualDeclaration() throws Exception {
        final Path db = writeNestedGraph("fix");
        // the finding's shape on disk: the parent's fragment declares the nested class
        final Path fragment = db.resolve("data").resolve("TbNestedGalaxy").resolve("TbNestedGalaxy-ng-1.yaml");
        assertTrue(Files.exists(fragment), "the parent fragment exists");
        final String text = new String(Files.readAllBytes(fragment), StandardCharsets.UTF_8);
        assertTrue(text.contains(TbNestedPlanet.class.getName()),
                "the fragment carries the nested class: spelling (the finding's shape)");
        // the STRICT reopen — the default config, no allowance, no declaration
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("tb-nest-r-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final TbNestedGalaxy loaded = (TbNestedGalaxy) storage.load(TbNestedGalaxy.class, "ng-1", tx);
            assertNotNull(loaded, "the parent loads in the strict posture");
            assertEquals(2, loaded.getPlanets().size(),
                    "the nested children serve WITHOUT the manual addTrustedClasses declaration"
                            + " (the named-closure trust)");
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("гейт стоит: чужое имя во фрагменте отказывает и после замыкания (называет класс)")
    public void injectedForeignName_StillRefusesAfterTheClosureTrust() throws Exception {
        final Path db = writeNestedGraph("gate");
        final Path fragment = db.resolve("data").resolve("TbNestedGalaxy").resolve("TbNestedGalaxy-ng-1.yaml");
        final String original = new String(Files.readAllBytes(fragment), StandardCharsets.UTF_8);
        Files.write(fragment, original.replace(TbNestedGalaxy.class.getName(), "com.attacker.Evil")
                .getBytes(StandardCharsets.UTF_8));
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("tb-nest-g-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Exception failure = assertThrows(Exception.class,
                    () -> storage.load(TbNestedGalaxy.class, "ng-1", tx),
                    "the injected foreign name refuses in the strict posture");
            final String message = String.valueOf(failure.getMessage()) + stackOf(failure);
            assertTrue(message.contains("TRUST BOUNDARY"), "the refusal names the boundary: " + message);
            assertTrue(message.contains("com.attacker.Evil"), "the refusal names the class: " + message);
            storage.rollbackTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("взаимный граф: замыкание циклобезопасно (parent-child-parent), строгая поза читает")
    public void mutualGraph_TheClosureWalkIsCycleSafe() throws Exception {
        // the child carries the @XdStorageParentObject back-link — the field graph is
        // MUTUAL (galaxy -> planet -> galaxy); the closure walk must terminate on the
        // visited set and the strict read must serve the whole graph
        final Path db = folder.resolve("mutual");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("tb-nest-m-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final TbNestedGalaxy galaxy = new TbNestedGalaxy();
            galaxy.setId("mg-1");
            galaxy.setName("mutual");
            galaxy.addPlanet(new TbNestedPlanet("mg-1-p-0", "alpha"));
            galaxy.addPlanet(new TbNestedPlanet("mg-1-p-1", "beta"));
            storage.save(galaxy, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        // the strict reopen: the walk terminated (no stack overflow) and the graph serves
        storage = XdStorageProvider.newOrGetFileStorage("tb-nest-mr-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final TbNestedGalaxy loaded = (TbNestedGalaxy) storage.load(TbNestedGalaxy.class, "mg-1", tx);
            assertNotNull(loaded, "the mutual graph loads in the strict posture");
            assertEquals(2, loaded.getPlanets().size(), "the children serve");
            storage.commitTransaction(tx);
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
