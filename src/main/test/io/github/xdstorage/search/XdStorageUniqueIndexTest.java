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

package io.github.xdstorage.search;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * APPASKS A-4 (docs/tasks/2.3.0/12): the unique-index flag. The declared
 * {@code unique = true} on {@code @XdStorageObjectSearchIndex} vetoes the
 * duplicate by the FIRST index field (the seek key) at the write side: the save
 * of a record whose key already sits in the index refuses with the named
 * exception («already holds»), the same-record update is exempt (the own id),
 * the delete frees the key, and the non-unique indexes on the same class keep
 * answering duplicates. The null key stays unindexed — the multiple nulls are
 * allowed (the SQL-standard semantics). TDD: this file ran RED against the
 * pre-implementation tree (the attribute did not exist — the compile-red).
 */
@DisplayName("APPASKS A-4: the unique-index flag — the seek veto, the own-id exemption, the MODEL.yaml row")
public class XdStorageUniqueIndexTest {

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "by_name", indexFieldNames = {"name"}, unique = true)
    @XdStorageObjectSearchIndex(indexName = "by_tag", indexFieldNames = {"tag"})
    public static class UniqueRecord {
        @XdStorageObjectId
        private Long id;
        private String name;
        private String tag;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getName() { return name; }
        public void setName(final String name) { this.name = name; }
        public String getTag() { return tag; }
        public void setTag(final String tag) { this.tag = tag; }
    }

    @TempDir
    Path temp;

    private IXdFileStorage open(final String name) {
        return XdStorageProvider.newOrGetFileStorage("unique-" + name + "-" + System.nanoTime(),
                temp.resolve(name).toString());
    }

    private UniqueRecord record(final Long id, final String name, final String tag) {
        final UniqueRecord r = new UniqueRecord();
        r.setId(id);
        r.setName(name);
        r.setTag(tag);
        return r;
    }

    @Test
    @DisplayName("save ×2 одного name → второй отказ «already holds» с значением и id")
    public void duplicateSaveRefusesNamingTheHolder() throws Exception {
        final IXdFileStorage storage = open("dup-save");
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                storage.save(record(null, "alpha", "t1"), tx);
                storage.commitTransaction(tx);
            } catch (final Exception failure) {
                storage.rollbackTransaction(tx);
                throw failure;
            }
            final IXdStorageTransaction second = storage.beginTransaction(60_000L);
            final XdStorageException refused = assertThrows(XdStorageException.class,
                    () -> storage.save(record(null, "alpha", "t2"), second),
                    "the second save of the same unique key refuses");
            try {
                assertTrue(refused.getMessage().contains("already holds"),
                        "the refusal names the holder: " + refused.getMessage());
                assertTrue(refused.getMessage().contains("alpha"),
                        "the refusal carries the value: " + refused.getMessage());
            } finally {
                storage.rollbackTransaction(second);
            }
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("update той же записи = не вето на собственный id")
    public void ownIdUpdateIsExempt() throws Exception {
        final IXdFileStorage storage = open("own-update");
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            UniqueRecord saved;
            try {
                saved = record(null, "alpha", "t1");
                storage.save(saved, tx);
                storage.commitTransaction(tx);
            } catch (final Exception failure) {
                storage.rollbackTransaction(tx);
                throw failure;
            }
            final IXdStorageTransaction update = storage.beginTransaction(60_000L);
            try {
                saved.setTag("t1-changed");
                storage.update(saved, update);
                storage.commitTransaction(update);
            } catch (final Exception failure) {
                storage.rollbackTransaction(update);
                throw failure;
            }
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("update другой записи на существующее name = вето")
    public void foreignIdUpdateVetoes() throws Exception {
        final IXdFileStorage storage = open("foreign-update");
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                storage.save(record(null, "alpha", "t1"), tx);
                storage.save(record(null, "beta", "t2"), tx);
                storage.commitTransaction(tx);
            } catch (final Exception failure) {
                storage.rollbackTransaction(tx);
                throw failure;
            }
            final IXdStorageTransaction update = storage.beginTransaction(60_000L);
            try {
                final UniqueRecord beta = record(2L, "alpha", "t2");
                final XdStorageException veto = assertThrows(XdStorageException.class,
                        () -> storage.update(beta, update),
                        "the update onto another record's unique key vetoes");
                assertTrue(veto.getMessage().contains("already holds"),
                        "the veto names the holder: " + veto.getMessage());
            } finally {
                storage.rollbackTransaction(update);
            }
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("delete освобождает ключ → повторный save проходит")
    public void deleteFreesTheKey() throws Exception {
        final IXdFileStorage storage = open("delete-frees");
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            UniqueRecord saved;
            try {
                saved = record(null, "alpha", "t1");
                storage.save(saved, tx);
                storage.commitTransaction(tx);
            } catch (final Exception failure) {
                storage.rollbackTransaction(tx);
                throw failure;
            }
            final IXdStorageTransaction remove = storage.beginTransaction(60_000L);
            try {
                storage.delete(saved, remove);
                storage.commitTransaction(remove);
            } catch (final Exception failure) {
                storage.rollbackTransaction(remove);
                throw failure;
            }
            final IXdStorageTransaction again = storage.beginTransaction(60_000L);
            try {
                storage.save(record(null, "alpha", "t2"), again);
                storage.commitTransaction(again);
            } catch (final Exception failure) {
                storage.rollbackTransaction(again);
                throw failure;
            }
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("не-unique индекс = дубликаты проходят; null-ключи кратны")
    public void nonUniqueIndexServesDuplicatesAndNullsMultiply() throws Exception {
        final IXdFileStorage storage = open("non-unique");
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                storage.save(record(null, "alpha", "same-tag"), tx);
                storage.save(record(null, "beta", "same-tag"), tx);
                // the null unique keys are not indexed — the multiples are allowed
                storage.save(record(null, null, "t3"), tx);
                storage.save(record(null, null, "t4"), tx);
                storage.commitTransaction(tx);
            } catch (final Exception failure) {
                storage.rollbackTransaction(tx);
                throw failure;
            }
            final IXdStorageTransaction read = storage.beginTransaction(60_000L);
            try {
                assertEquals(2, storage.load(UniqueRecord.class, "by_tag", new XdStorageSearchQuery(
                                new XdStoragePrimaryCriterion(
                                        io.github.xdstorage.search.query.IXdStorageCriterionOperator.EQUALS,
                                        "same-tag"), null), read).size(),
                        "the non-unique index serves the duplicates");
                assertEquals(4, storage.load(UniqueRecord.class, "by_tag", new XdStorageSearchQuery(), read).size(),
                        "the null unique keys did not veto anything");
                storage.rollbackTransaction(read);
            } catch (final Exception readFailure) {
                storage.rollbackTransaction(read);
                throw readFailure;
            }
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("MODEL.yaml несёт «unique: true» в строке unique-индекса и не несёт в прочих")
    public void modelYamlCarriesTheUniqueRow() throws Exception {
        final IXdFileStorage storage = open("model-yaml");
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                storage.save(record(null, "alpha", "t1"), tx);
                storage.commitTransaction(tx);
            } catch (final Exception failure) {
                storage.rollbackTransaction(tx);
                throw failure;
            }
            storage.shutdown();
            final Path model = temp.resolve("model-yaml").resolve("MODEL.yaml");
            assertTrue(java.nio.file.Files.exists(model), "MODEL.yaml exists at the folder root");
            final String modelText = new String(Files.readAllBytes(model), StandardCharsets.UTF_8);
            assertTrue(modelText.contains("unique: true"),
                    "the unique flag lands in MODEL.yaml: " + modelText);
            // the row-level shape: the unique row sits in the by_name index block, not by_tag
            final int byNameBlock = modelText.indexOf("name: 'by_name'");
            final int byTagBlock = modelText.indexOf("name: 'by_tag'");
            assertTrue(byNameBlock >= 0 && byTagBlock > byNameBlock, "the index blocks order");
            final String byNameSlice = modelText.substring(byNameBlock, byTagBlock);
            assertTrue(byNameSlice.contains("unique: true"),
                    "the by_name block carries the flag: " + byNameSlice);
            final String byTagSlice = modelText.substring(byTagBlock);
            assertTrue(!byTagSlice.contains("unique: true"),
                    "the by_tag block does not carry the flag");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("гонка в одной транзакции: save ×2 одного name — второй вето (read-your-own-writes seek)")
    public void sameTransactionDuplicateVetoes() throws Exception {
        final IXdFileStorage storage = open("same-tx");
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                storage.save(record(null, "alpha", "t1"), tx);
                final XdStorageException veto = assertThrows(XdStorageException.class,
                        () -> storage.save(record(null, "alpha", "t2"), tx),
                        "the same-tx duplicate vetoes — the staged seek sees the first save");
                assertTrue(veto.getMessage().contains("already holds"),
                        "the veto names the holder: " + veto.getMessage());
                storage.rollbackTransaction(tx);
            } catch (final Exception failure) {
                storage.rollbackTransaction(tx);
                throw failure;
            }
            // the serial-commit race: the first tx commits, the second sees the holder
            final IXdStorageTransaction first = storage.beginTransaction(60_000L);
            try {
                storage.save(record(null, "serial", "s1"), first);
                storage.commitTransaction(first);
            } catch (final Exception failure) {
                storage.rollbackTransaction(first);
                throw failure;
            }
            final IXdStorageTransaction secondTx = storage.beginTransaction(60_000L);
            final XdStorageException serialVeto = assertThrows(XdStorageException.class,
                    () -> storage.save(record(null, "serial", "s2"), secondTx),
                    "the post-commit duplicate vetoes — the committed holder is visible");
            try {
                assertTrue(serialVeto.getMessage().contains("already holds"),
                        "the serial veto names the holder: " + serialVeto.getMessage());
            } finally {
                storage.rollbackTransaction(secondTx);
            }
        } finally {
            storage.shutdown();
        }
    }
}
