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

package io.github.xdstorage.loadsuite;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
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

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Пин APPASKS A-2 / 10 F-B (docs/tasks/2.3.0/12, docs/tasks/2.3.0/10): имя индекса, не
 * объявленного в {@code @XdStorageObjectSearchIndex}, отказывает ГРОМКО на каждом входе
 * поиска — молчаливая пустота = TME9-класс сокрытия. Громкий прецедент = раунд 76
 * («required index '…' for class … doesn't exist»). Один тест-метод на каждый вход:
 * load по индексу, count по индексу, explain по индексу.
 */
@DisplayName("A-2: an undeclared index name refuses loudly on every search entry")
public class UnknownIndexLoudnessPinTest {

    private static final String UNKNOWN = "no_such_index";

    @TempDir
    Path temp;

    private IXdFileStorage seeded() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("unk-idx-pin-"
                + System.nanoTime(), temp.resolve("db").toString(), XdStorageConfig.builder().build());
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            storage.save(LsArm.CLASS_HASH.newAccount("a", "b0", 1L), tx);
            storage.commitTransaction(tx);
        } catch (final Exception seedFailure) {
            storage.rollbackTransaction(tx);
            throw seedFailure;
        }
        return storage;
    }

    @FunctionalInterface
    private interface LoudCall {
        void run() throws Exception;
    }

    private static void assertLoud(final LoudCall call, final String entry) {
        try {
            call.run();
        } catch (final XdStorageException loud) {
            assertTrue(loud.getMessage().contains(UNKNOWN) && loud.getMessage().contains("index"),
                    entry + ": the refusal must name the unknown index: " + loud.getMessage());
            return;
        } catch (final Exception other) {
            fail(entry + ": refused, but not with the named XdStorageException: " + other, other);
        }
        fail(entry + ": the undeclared index answered silently (the empty response) — the "
                + "TME9-class concealment");
    }

    @Test
    @DisplayName("load по необъявленному индексу — громкий отказ")
    public void loadByUnknownIndexRefusesLoudly() throws Exception {
        final IXdFileStorage storage = seeded();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            assertLoud(() -> storage.load(
                    (Class<LsAccount>) (Class<?>) LsAccountClassHash.class, UNKNOWN,
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, "b0"), null), tx),
                    "load(Class, indexName, query)");
            storage.rollbackTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("count по необъявленному индексу — громкий отказ")
    public void countByUnknownIndexRefusesLoudly() throws Exception {
        final IXdFileStorage storage = seeded();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            assertLoud(() -> storage.count(LsAccountClassHash.class, UNKNOWN,
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, "b0"), null), tx),
                    "count(Class, indexName, query)");
            storage.rollbackTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("explain по необъявленному индексу — громкий отказ")
    public void explainByUnknownIndexRefusesLoudly() throws Exception {
        final IXdFileStorage storage = seeded();
        try {
            assertLoud(() -> storage.explain(LsAccountClassHash.class, UNKNOWN,
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, "b0"), null)),
                    "explain(Class, indexName, query)");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("ОБЪЯВЛЕННЫЙ индекс, дерево которого отсутствует в папке при живых записях — громкий отказ")
    public void declaredIndexWithoutItsTreeRefusesLoudly() throws Exception {
        final IXdFileStorage storage = seeded();
        try {
            storage.shutdown();
            // the tree headers die; the records live (data/<Class> untouched) — the index
            // IS declared, its serving tree is gone: the silent-empty shape
            final File btreeDir = new File(temp.resolve("db").toString(), "indexes/XdStorageBTree");
            final File[] heads = btreeDir.listFiles((dir, name) -> name.startsWith("XdStorageBTree-"));
            for (final File head : heads) {
                Files.delete(head.toPath());
            }

            final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage("unk-idx-pin-tree",
                    temp.resolve("db").toString(), XdStorageConfig.builder().build());
            try {
                Throwable thrown = null;
                final IXdStorageTransaction tx = reopened.beginTransaction(60_000L);
                try {
                    reopened.load((Class<LsAccount>) (Class<?>) LsAccountClassHash.class, "ls_cls_hash_bucket",
                            new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                                    IXdStorageCriterionOperator.EQUALS, "b0"), null), tx);
                } catch (final Exception failure) {
                    thrown = failure;
                } finally {
                    reopened.rollbackTransaction(tx);
                }
                assertTrue(thrown != null && thrown.getMessage().contains("is declared but its search tree"
                                + " is missing"),
                        "the declared index without its tree must refuse with the tree-missing message: "
                                + (thrown == null ? "NO REFUSAL (the silent empty)" : thrown.getMessage()));
            } finally {
                reopened.shutdown();
            }
        } finally {
            storage.shutdown();
        }
    }
}
