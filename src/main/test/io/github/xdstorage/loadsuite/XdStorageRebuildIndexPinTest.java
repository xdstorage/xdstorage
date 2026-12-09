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
import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Пин E11 (docs/tasks/2.3.0/08): ПУБЛИЧНЫЙ ремонт испорченного индекса —
 * {@code rebuildSearchIndex(Class, index)} перестраивает дерево из записей атомарно,
 * без ручного удаления файлов. Красный до E11: публичной поверхности не было —
 * испорченный индекс отвечал громким отказом (A-2) с единственным «рецептом»
 * re-population, ремонт публичными средствами был невозможен.
 *
 * <p>Повреждение = рецепт из GUIDE: файлы дерева (index+key headers) удалены при
 * закрытом хранилище, записи живы.</p>
 */
@DisplayName("E11: the hand-damaged index is repaired by the public rebuild")
public class XdStorageRebuildIndexPinTest {

    @TempDir
    Path temp;

    private IXdFileStorage seeded() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("rebuild-pin-"
                + System.nanoTime(), temp.resolve("db").toString(), XdStorageConfig.builder().build());
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            storage.save(LsArm.CLASS_HASH.newAccount("a", "b0", 1L), tx);
            storage.save(LsArm.CLASS_HASH.newAccount("b", "b0", 2L), tx);
            storage.save(LsArm.CLASS_HASH.newAccount("c", "b1", 3L), tx);
            storage.commitTransaction(tx);
        } catch (final Exception seedFailure) {
            storage.rollbackTransaction(tx);
            throw seedFailure;
        }
        return storage;
    }

    private static void deleteTreeHeads(final Path folder) throws Exception {
        final File btreeDir = new File(folder.toString(), "indexes/XdStorageBTree");
        int deleted = 0;
        for (final File head : btreeDir.listFiles((dir, name) -> name.startsWith("XdStorageBTree-"))) {
            Files.delete(head.toPath());
            ++deleted;
        }
        org.junit.jupiter.api.Assertions.assertEquals(2, deleted,
                "the fixture: both tree headers of the pair deleted");
    }

    private Collection<LsAccount> findByBucket(final IXdFileStorage storage, final String bucket)
            throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.load((Class<LsAccount>) (Class<?>) LsAccountClassHash.class,
                    "ls_cls_hash_bucket", new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, bucket), null), tx);
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    @Test
    @DisplayName("испорченный индекс: до rebuild — громкий отказ; rebuildSearchIndex — поиск отвечает всеми")
    public void theHandDamagedIndexIsRepairedByThePublicRebuild() throws Exception {
        final IXdFileStorage storage = seeded();
        try {
            storage.shutdown();
            deleteTreeHeads(temp.resolve("db"));

            final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage("rebuild-pin-2",
                    temp.resolve("db").toString(), XdStorageConfig.builder().build());
            try {
                // THE RED-BEFORE SHAPE: without E11 the folder was unrepairable by public
                // means — the search refused (A-2) and the only remedy was the hand-deletion
                final IXdStorageTransaction tx = reopened.beginTransaction(60_000L);
                final XdStorageException damaged = assertThrows(XdStorageException.class,
                        () -> reopened.load((Class<LsAccount>) (Class<?>) LsAccountClassHash.class,
                                "ls_cls_hash_bucket", new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                                        IXdStorageCriterionOperator.EQUALS, "b0"), null), tx));
                assertTrue(damaged.getMessage().contains("search tree is missing"),
                        "the damaged shape: " + damaged.getMessage());

                // THE PUBLIC REPAIR (E11)
                reopened.rebuildSearchIndex(LsAccountClassHash.class, "ls_cls_hash_bucket");
                reopened.rollbackTransaction(tx);

                assertEquals(2, findByBucket(reopened, "b0").size(),
                        "the rebuilt index answers every matching record");
                assertEquals(1, findByBucket(reopened, "b1").size(),
                        "the sibling bucket intact after the rebuild");
            } finally {
                reopened.shutdown();
            }

            // the rebuild is durable across the reopen
            final IXdFileStorage finalCheck = XdStorageProvider.newOrGetFileStorage("rebuild-pin-3",
                    temp.resolve("db").toString(), XdStorageConfig.builder().build());
            try {
                assertEquals(2, findByBucket(finalCheck, "b0").size(),
                        "the rebuilt tree survives the reopen");
            } finally {
                finalCheck.shutdown();
            }
        } finally {
            // the last instance already closed; the folder is done
        }
    }

    @Test
    @DisplayName("необъявленное имя индекса отказывает громко и на rebuild")
    public void theRebuildRefusesTheUndeclaredIndex() throws Exception {
        final IXdFileStorage storage = seeded();
        try {
            final XdStorageException loud = assertThrows(XdStorageException.class,
                    () -> storage.rebuildSearchIndex(LsAccountClassHash.class, "no_such_index"));
            assertTrue(loud.getMessage().contains("no_such_index"),
                    "the refusal names the index: " + loud.getMessage());
        } finally {
            storage.shutdown();
        }
    }
}
