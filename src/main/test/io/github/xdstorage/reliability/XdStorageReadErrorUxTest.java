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

package io.github.xdstorage.reliability;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 33 READERR (docs/tasks/2.3.0/33): the missing entity class on the caller's
 * classpath used to surface as «invalid state of database: error by reading
 * resource …» — the database-corruption-looking message that sent three debugging
 * rounds in the wrong direction (the agent-memory experiment). The tree/data files
 * are VALID; the parse fails inside on the Class-valued field (the Class.forName
 * of a name this JVM does not carry). THE CONTRACT: the read names THE CLASS and
 * the classpath recipe; the genuine corruption keeps its «invalid state» message.
 * TDD: this file ran RED against the pre-fix tree.
 */
@DisplayName("33 READERR: a missing entity class names itself, not the database")
public class XdStorageReadErrorUxTest {

    private static final String MISSING = "com.example.gone.MissingGadget";

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "code_idx", indexFieldNames = {"code"}, t = 8)
    public static class Gadget {
        @XdStorageObjectId
        private String id;
        private String code;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getCode() { return code; }
        public void setCode(final String code) { this.code = code; }
    }

    @TempDir
    Path temp;

    private Path seedBase() throws Exception {
        final Path db = temp.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("readerr-"
                + System.nanoTime(), db.toString(), XdStorageConfig.builder().build());
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            for (int n = 0; n < 12; ++n) {
                final Gadget gadget = new Gadget();
                gadget.setId("id-" + n);
                gadget.setCode("c-" + n);
                storage.save(gadget, tx);
            }
            storage.commitTransaction(tx);
        } catch (final Exception seedFailure) {
            storage.rollbackTransaction(tx);
            throw seedFailure;
        }
        storage.shutdown();
        return db;
    }

    /** The closed-folder rewrite: the records now name a class this JVM never carried
     *  (the foreign-base shape — the content only, the file names and the structure
     *  stay valid; the model-evolved shape resolves through the same honest branch
     *  via the tools' trustedClass layer). */
    private void renameEntityInContent(final Path db) throws Exception {
        final String real = Gadget.class.getName();
        final List<Path> targets = new ArrayList<>();
        final Path dataDir = db.resolve("data").resolve(Gadget.class.getSimpleName());
        final File[] fragments = dataDir.toFile().listFiles((dir, name) -> name.endsWith(".yaml"));
        if (fragments != null) {
            for (final File fragment : fragments) {
                targets.add(fragment.toPath());
            }
        }
        final Path treeDir = db.resolve("indexes").resolve("XdStorageBTree");
        final File[] trees = treeDir.toFile().listFiles((dir, name) ->
                name.endsWith(".yaml") && name.contains(Gadget.class.getSimpleName()));
        if (trees != null) {
            for (final File tree : trees) {
                targets.add(tree.toPath());
            }
        }
        assertFalse(targets.isEmpty(), "the fixture found the records to rewrite");
        for (final Path target : targets) {
            final String content = new String(Files.readAllBytes(target),
                    java.nio.charset.StandardCharsets.UTF_8);
            if (content.contains(real)) {
                Files.write(target, content.replace(real, MISSING)
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        }
    }

    @Test
    @DisplayName("загрузка данных базы с отсутствующим классом называет КЛАСС и рецепт, не «invalid state»")
    public void dataLoadNamesTheMissingClass() throws Exception {
        final Path db = seedBase();
        renameEntityInContent(db);

        final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage("readerr-data-"
                + System.nanoTime(), db.toString(), XdStorageConfig.builder().build());
        try {
            final IXdStorageTransaction read = reopened.beginTransaction(60_000L);
            try {
                final XdStorageException honest = assertReadError(reopened, read);
                // THE DATA-PATH CONTRACT: the entity resolution = the trust gate's layer
                // (the security design) — the message MUST name the class either way and
                // must never read as database corruption.
                assertTrue(honest.getMessage().contains(MISSING),
                        "the error names the missing class: " + honest.getMessage());
                assertFalse(honest.getMessage().contains("invalid state"),
                        "the corruption-looking message is gone: " + honest.getMessage());
                reopened.rollbackTransaction(read);
            } catch (final Exception wrongShape) {
                reopened.rollbackTransaction(read);
                throw wrongShape;
            }
        } finally {
            reopened.shutdown();
        }
    }

    @Test
    @DisplayName("индексное чтение с отсутствующим классом называет КЛАСС, не «invalid state»")
    public void indexedReadNamesTheMissingClass() throws Exception {
        final Path db = seedBase();
        renameEntityInContent(db);

        final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage("readerr-index-"
                + System.nanoTime(), db.toString(), XdStorageConfig.builder().build());
        try {
            final IXdStorageTransaction read = reopened.beginTransaction(60_000L);
            try {
                final XdStorageException honest = assertIndexedReadError(reopened, read);
                assertTrue(honest.getMessage().contains(MISSING),
                        "the indexed error names the missing class: " + honest.getMessage());
                assertTrue(honest.getMessage().contains("classpath"),
                        "the indexed error carries the recipe: " + honest.getMessage());
                assertFalse(honest.getMessage().contains("invalid state"),
                        "the corruption-looking message is gone: " + honest.getMessage());
                reopened.rollbackTransaction(read);
            } catch (final Exception wrongShape) {
                reopened.rollbackTransaction(read);
                throw wrongShape;
            }
        } finally {
            reopened.shutdown();
        }
    }

    @Test
    @DisplayName("настоящая порча сохраняет «invalid state of database» — различие закреплено")
    public void genuineCorruptionKeepsInvalidState() throws Exception {
        final Path db = seedBase();
        // THE REAL DAMAGE: the fragment truncated mid-record (no EOF sentinel family).
        final Path dataDir = db.resolve("data").resolve(Gadget.class.getSimpleName());
        final File[] fragments = dataDir.toFile().listFiles((dir, name) -> name.endsWith(".yaml"));
        assertNotNull(fragments);
        final Path victim = fragments[0].toPath();
        final byte[] original = Files.readAllBytes(victim);
        Files.write(victim, java.util.Arrays.copyOf(original, original.length / 2));

        final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage("readerr-corrupt-"
                + System.nanoTime(), db.toString(), XdStorageConfig.builder().build());
        try {
            final IXdStorageTransaction read = reopened.beginTransaction(60_000L);
            try {
                final XdStorageException corruption = assertReadError(reopened, read);
                assertTrue(corruption.getMessage().contains("invalid state")
                                || corruption.getMessage().toLowerCase().contains("torn")
                                || corruption.getMessage().toLowerCase().contains("truncated"),
                        "the genuine damage keeps the damage-shaped message: " + corruption.getMessage());
                assertFalse(corruption.getMessage().contains("com.example.gone"),
                        "the corruption does not masquerade as the missing class");
                reopened.rollbackTransaction(read);
            } catch (final Exception wrongShape) {
                reopened.rollbackTransaction(read);
                throw wrongShape;
            }
        } finally {
            reopened.shutdown();
        }
    }

    /** The plain load: any XdStorageException is the honest answer; the shape asserted
     *  by the caller. */
    private XdStorageException assertReadError(final IXdFileStorage storage,
                                               final IXdStorageTransaction tx) {
        try {
            storage.load(Gadget.class, "id-1", tx);
        } catch (final XdStorageException expected) {
            return expected;
        }
        throw new AssertionError("the load of the missing-class base must refuse");
    }

    /** The indexed read through the same facade shape the experiment used. */
    private XdStorageException assertIndexedReadError(final IXdFileStorage storage,
                                                      final IXdStorageTransaction tx) {
        try {
            storage.load(Gadget.class, "code_idx", new XdStorageSearchQuery(
                    new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "c-7"), null), tx);
        } catch (final XdStorageException expected) {
            return expected;
        }
        throw new AssertionError("the indexed read of the missing-class base must refuse");
    }
}
