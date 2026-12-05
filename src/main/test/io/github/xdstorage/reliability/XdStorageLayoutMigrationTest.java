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

import io.github.xdstorage.BenchmarkEntity;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectIdIndexType;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.index.XdStorageIndexType;

/**
 * W-4e (docs/tasks/2.2.0/07-indexes-subdirectory): the indexes/ layout migration contract.
 *
 * <p>Migration moves legacy B+Tree/node files (data/XdStorageBTree/, data/XdStorageBTreeNode/)
 * and legacy id-index files (index/) into a dedicated indexes/ subdirectory at storage open.
 * Journals are NOT moved by the FOLDER migration — the task-24/54 journal-naming chains
 * own them: the data journals live in data/&lt;class&gt;/journal/, and an index journal found
 * under indexes/&lt;class&gt;/journal/ (the dev-train spelling) settles into
 * data/&lt;class&gt;/journal/ at its resource's first prepare (task 54 JRNLDATA).
 *
 * <p>Scope of this class:
 * <ul>
 *   <li>One-time migration of each legacy layout on open</li>
 *   <li>Idempotency: re-opening after migration is a no-op</li>
 *   <li>Combined legacy (BTree + BTreeNode + index/ present together)</li>
 *   <li>Journals are never touched by the folder migration (the chains settle them)</li>
 *   <li>New storage: indexes/ created from scratch</li>
 * </ul>
 */
@DisplayName("W-4e: indexes/ layout migration (IDXLAYOUT)")
public class XdStorageLayoutMigrationTest {

    @TempDir
    Path tempDir;

    // ───────────────────────────────────────────────────────────────────────────────
    // 1. Legacy index/ → indexes/ (id-index layout)
    // ───────────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Legacy index/ → indexes/ (id-index layout): files move into indexes/")
    public void testLegacyIndexDirectoryMigratedToIndexes() throws Exception {
        final Path dir = tempDir.resolve("legacy-idindex-db");
        Files.createDirectories(dir);

        // Simulate legacy id-index layout: index/ dir with a class file
        final Path indexDir = Files.createDirectories(dir.resolve("index"));
        final Path indexFile = indexDir.resolve("BenchmarkEntity.yaml");
        Files.write(indexFile, "# legacy index file\n".getBytes());

        // Simulate a format marker so the storage recognises the folder
        writeFormatMarker(dir);

        // Open storage — the migration should move index/ → indexes/
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("migrate-idindex", dir.toString(), 64);
        try {
            // Verify migration: index/ is gone, indexes/ exists
            assertFalse(Files.exists(dir.resolve("index")),
                    "legacy index/ must be moved (not left behind)");
            assertTrue(Files.exists(dir.resolve("indexes")),
                    "indexes/ directory must exist after migration");
            assertTrue(Files.exists(dir.resolve("indexes/BenchmarkEntity.yaml")),
                    "index file moved to indexes/");
        } finally {
            storage.shutdown();
        }
    }

    // ───────────────────────────────────────────────────────────────────────────────
    // 2. Legacy data/XdStorageBTree/ → indexes/XdStorageBTree/
    // ───────────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Legacy data/XdStorageBTree/ → indexes/XdStorageBTree/")
    public void testLegacyBTreeDirectoryMigrated() throws Exception {
        final Path dir = tempDir.resolve("legacy-btree-db");
        Files.createDirectories(dir);

        final Path dataDir = Files.createDirectories(dir.resolve("data"));
        final Path btreeDir = Files.createDirectories(dataDir.resolve("XdStorageBTree"));
        Files.write(btreeDir.resolve("BenchmarkEntity.yaml"), "btree data\n".getBytes());

        // Also create a node dir (to be moved)
        final Path bnodeDir = Files.createDirectories(dataDir.resolve("XdStorageBTreeNode"));
        Files.write(bnodeDir.resolve("BenchmarkEntity.yaml"), "node data\n".getBytes());

        writeFormatMarker(dir);

        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("migrate-btree", dir.toString(), 64);
        try {
            assertTrue(Files.exists(dir.resolve("indexes")), "indexes/ must exist");
            assertTrue(Files.exists(dir.resolve("indexes/XdStorageBTree")), "XdStorageBTree moved");
            assertTrue(Files.exists(dir.resolve("indexes/XdStorageBTreeNode")), "XdStorageBTreeNode moved");
            assertFalse(Files.exists(dir.resolve("data/XdStorageBTree")), "legacy BTree must be gone");
            assertFalse(Files.exists(dir.resolve("data/XdStorageBTreeNode")), "legacy BTreeNode must be gone");
        } finally {
            storage.shutdown();
        }
    }

    // ───────────────────────────────────────────────────────────────────────────────
    // 3. Idempotency: re-opening after migration is a no-op
    // ───────────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Re-opening after migration is idempotent (no re-migration)")
    public void testMigrationIdempotentOnReopen() throws Exception {
        final Path dir = tempDir.resolve("idempotent-migrate-db");
        Files.createDirectories(dir);

        // First open: create migration
        final IXdFileStorage storage1 = XdStorageProvider.newOrGetFileStorage("idem-migrate", dir.toString(), 64);
        storage1.shutdown();

        // Verify once: indexes/ exists, legacy dirs gone
        assertTrue(Files.exists(dir.resolve("indexes")));
        assertFalse(Files.exists(dir.resolve("data/XdStorageBTree")));
        assertFalse(Files.exists(dir.resolve("data/XdStorageBTreeNode")));

        // Second open: should not error, should not re-migrate (no legacy dirs to move)
        final IXdFileStorage storage2 = XdStorageProvider.newOrGetFileStorage("idem-migrate", dir.toString(), 64);
        try {
            // Storage works fine — no re-migration errors
            final IXdStorageTransaction tx = storage2.beginTransaction();
            storage2.save(new BenchmarkEntity("idem-1", "ok"), tx);
            tx.commit();

            // After second open, everything still correct
            assertTrue(Files.exists(dir.resolve("indexes")));
            assertFalse(Files.exists(dir.resolve("data/XdStorageBTree")));
        } finally {
            storage2.shutdown();
        }
    }

    // ───────────────────────────────────────────────────────────────────────────────
    // 4. Combined legacy: all legacy dirs present at once
    // ───────────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Combined legacy: index/ + data/BTree + data/BTreeNode all migrated together")
    public void testCombinedLegacyMigration() throws Exception {
        final Path dir = tempDir.resolve("combined-legacy-db");
        Files.createDirectories(dir);

        // All legacy directories
        Files.createDirectories(dir.resolve("index"));
        Files.write(dir.resolve("index").resolve("CombinedEntity.yaml"), "idx\n".getBytes());

        Files.createDirectories(dir.resolve("data/XdStorageBTree"));
        Files.write(dir.resolve("data/XdStorageBTree").resolve("CombinedEntity.yaml"), "btree\n".getBytes());

        Files.createDirectories(dir.resolve("data/XdStorageBTreeNode"));
        Files.write(dir.resolve("data/XdStorageBTreeNode").resolve("CombinedEntity.yaml"), "bnode\n".getBytes());

        writeFormatMarker(dir);

        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("combined-migrate", dir.toString(), 64);
        try {
            assertFalse(Files.exists(dir.resolve("index")), "legacy index/ must be gone");
            assertFalse(Files.exists(dir.resolve("data/XdStorageBTree")), "legacy BTree must be gone");
            assertFalse(Files.exists(dir.resolve("data/XdStorageBTreeNode")), "legacy BTreeNode must be gone");
            assertTrue(Files.exists(dir.resolve("indexes/XdStorageBTree")), "BTree moved to indexes/");
            assertTrue(Files.exists(dir.resolve("indexes/XdStorageBTreeNode")), "BTreeNode moved to indexes/");
            assertTrue(Files.exists(dir.resolve("indexes/CombinedEntity.yaml")), "id-index file moved to indexes/");
        } finally {
            storage.shutdown();
        }
    }

    // ───────────────────────────────────────────────────────────────────────────────
    // 5. Journals stay under indexes/<class>/journal/ (NOT moved to top-level)
    // ───────────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("LAYOUTMIG не трогает журналы; индексный журнал под indexes/ — дев-спеллинг, оседающий в " +
            "data/<class>/journal/ при prepare")
    public void testJournalsStayUnderIndexesClassJournal() throws Exception {
        final Path dir = tempDir.resolve("journals-stay-db");
        Files.createDirectories(dir);
        // the legacy layout: the BTree infra + the id-index base under data/
        final Path dataDir = Files.createDirectories(dir.resolve("data/BenchEntity"));
        Files.write(dataDir.resolve("index.yaml"), "objects:\n".getBytes());
        Files.write(dataDir.resolve("BenchEntity.yaml"), "objects:\n".getBytes());
        final Path btreeDir = Files.createDirectories(dir.resolve("data/XdStorageBTree"));
        Files.write(btreeDir.resolve("BenchEntity.yaml"), "trees:\n".getBytes());
        // the dev-train spelling of the id-index journal: indexes/<class>/journal/
        // (the pre-JRNLDATA primary) — the FOLDER migration must not touch it; the
        // journal-naming chain settles it into data/<class>/journal/ at the resource's
        // first prepare (task 54)
        final Path devJournal = Files.createDirectories(dir.resolve("indexes/BenchEntity/journal"))
                .resolve("index-journal.yaml");
        Files.write(devJournal, "- record:\n\tserial: 1\n\top: UPSERT\n".getBytes());
        writeFormatMarker(dir);

        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("journals-stay", dir.toString(), 64);
        try {
            // the folder migration moved the infra, never the journals
            assertTrue(Files.exists(dir.resolve("indexes/XdStorageBTree")), "the infra moved");
            // the dev-train journal: either still in place (the resource was never prepared)
            // or settled into data/<class>/journal/ by the prepare — NEVER deleted
            final boolean stillDev = Files.exists(devJournal);
            final boolean settled = Files.exists(dir.resolve("data/BenchEntity/journal/index-journal.yaml"));
            assertTrue(stillDev || settled,
                    "the dev-train index journal survives: in place or settled into data/, never lost");
        } finally {
            storage.shutdown();
        }
    }

    // ───────────────────────────────────────────────────────────────────────────────
    // 6. New storage: indexes/ created from scratch (no legacy dirs)
    // ───────────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("New storage: indexes/ created from scratch, no legacy dirs present")
    public void testNewStorageLayout() throws Exception {
        final Path dir = tempDir.resolve("new-storage-db");
        Files.createDirectories(dir);

        // No legacy dirs at all — a brand new storage
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("new-layout", dir.toString(), 64);
        try {
            // Use BTree-indexed entity to ensure indexes/ is created
            final IXdStorageTransaction tx = storage.beginTransaction();
            final CollapseForTest e1 = new CollapseForTest("n-1", "new");
            storage.save(e1, tx);
            final CollapseForTest e2 = new CollapseForTest("n-2", "new2");
            storage.save(e2, tx);
            tx.commit();

            // After write: indexes/ now exists (created lazily by atomic-file writes)
            assertTrue(Files.exists(dir.resolve("indexes")),
                    "indexes/ must exist after first BTree write");
            assertTrue(Files.exists(dir.resolve("indexes/XdStorageBTree")),
                    "indexes/XdStorageBTree must exist");
            assertTrue(Files.exists(dir.resolve("indexes/XdStorageBTreeNode")),
                    "indexes/XdStorageBTreeNode must exist");
            // data/ and structure/ exist (standard layout)
            assertTrue(Files.exists(dir.resolve("data")));
            assertTrue(Files.exists(dir.resolve("structure")));
            // No legacy dirs
            assertFalse(Files.exists(dir.resolve("index")));
            assertFalse(Files.exists(dir.resolve("data/XdStorageBTree")));
            assertFalse(Files.exists(dir.resolve("data/XdStorageBTreeNode")));

            // Verify data round-trips correctly
            storage.shutdown();
            final IXdFileStorage storage2 = XdStorageProvider.newOrGetFileStorage("new-layout", dir.toString(), 64);
            try {
                final IXdStorageTransaction tx2 = storage2.beginTransaction();
                final List<CollapseForTest> loaded = new java.util.ArrayList<>(storage2.load(CollapseForTest.class,
                        tx2));
                assertEquals(2, loaded.size(), "both entities must load after reopen");
                tx2.commit();
            } finally {
                storage2.shutdown();
            }
        } finally {
            storage.shutdown();
        }
    }

    // ───────────────────────────────────────────────────────────────────────────────
    // 7. Migration does NOT touch non-migration directories
    // ───────────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Migration does not touch data/ (non-BTree) or structure/ directories")
    public void testNonMigrationDirsUntouched() throws Exception {
        final Path dir = tempDir.resolve("untouched-dirs-db");
        Files.createDirectories(dir);

        // Create data/ with a regular entity dir (non-BTree)
        final Path entityDataDir = Files.createDirectories(dir.resolve("data").resolve("BenchmarkEntity"));
        Files.write(entityDataDir.resolve("BenchmarkEntity.yaml"), "entity data\n".getBytes());

        // Create structure/ dir
        final Path structureDir = Files.createDirectories(dir.resolve("structure"));
        Files.write(structureDir.resolve("BenchmarkEntity.yaml"), "struct data\n".getBytes());

        // Create a legacy BTree dir (should be moved)
        Files.createDirectories(dir.resolve("data/XdStorageBTree"));
        Files.write(dir.resolve("data/XdStorageBTree").resolve("BenchmarkEntity.yaml"), "btree\n".getBytes());

        writeFormatMarker(dir);

        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("untouched-db", dir.toString(), 64);
        try {
            // BTree moved
            assertTrue(Files.exists(dir.resolve("indexes/XdStorageBTree")));
            assertFalse(Files.exists(dir.resolve("data/XdStorageBTree")));
            // Regular entity data stays in data/
            assertTrue(Files.exists(dir.resolve("data/BenchmarkEntity/BenchmarkEntity.yaml")));
            // structure stays
            assertTrue(Files.exists(dir.resolve("structure/BenchmarkEntity.yaml")));
        } finally {
            storage.shutdown();
        }
    }

    // ───────────────────────────────────────────────────────────────────────────────
    // Test entity: BTree-indexed for observable indexes/ layout
    // ───────────────────────────────────────────────────────────────────────────────

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectIdIndexType(indexType = XdStorageIndexType.BTree, t = 4)
    public static class CollapseForTest {
        @XdStorageObjectId
        private String id;
        private String value;
        public CollapseForTest() {}
        public CollapseForTest(final String id, final String value) {
            this.id = id; this.value = value;
        }
        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getValue() { return value; }
        public void setValue(final String value) { this.value = value; }
    }

    // ───────────────────────────────────────────────────────────────────────────────
    // Helpers
    // ───────────────────────────────────────────────────────────────────────────────

    // ───────────────────────────────────────────────────────────────────────────────
    // 8. Task 51 (LAYOUTMIG): the loud failure contract + the format marker upgrade
    // ───────────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("LAYOUTMIG: сбой миграции (indexes/ заблокирован файлом) = ГРОМКИЙ отказ открытия, не " +
            "warn-and-continue")
    public void testMigrationFailureRefusesOpenLoudly() throws Exception {
        final Path dir = tempDir.resolve("mig-fail-db");
        Files.createDirectories(dir);
        // the legacy layout: the id-index bases under data/<Class>/
        final Path dataDir = Files.createDirectories(dir.resolve("data/SomeEntity"));
        Files.write(dataDir.resolve("index.yaml"), "objects:\n".getBytes());
        Files.write(dataDir.resolve("SomeEntity.yaml"), "objects:\n".getBytes());
        // a FILE named 'indexes' blocks the target directory creation
        Files.write(dir.resolve("indexes"), "not a directory\n".getBytes());
        writeFormatMarker(dir);

        final Exception refused = assertThrows(Exception.class,
                () -> XdStorageProvider.newOrGetFileStorage("mig-fail", dir.toString(), 64),
                "открытие с невыполнимой миграцией обязано отказаться громко — продолжение с"
                        + " молчаливо пустым индексом теряет данные на первой записи");
        assertTrue(String.valueOf(refused.getMessage()).contains("LAYOUTMIG")
                        || String.valueOf(refused.getCause()).contains("LAYOUTMIG"),
                "сообщение несёт сигнатуру миграции: " + refused.getMessage());
    }

    @Test
    @DisplayName("LAYOUTMIG: маркер апгрейдится до v3 после миграции; новая папка создаётся сразу с v3")
    public void testFormatMarkerUpgradedToV3() throws Exception {
        final Path dir = tempDir.resolve("mig-marker-db");
        Files.createDirectories(dir);
        final Path dataDir = Files.createDirectories(dir.resolve("data/SomeEntity"));
        Files.write(dataDir.resolve("index.yaml"), "objects:\n".getBytes());
        writeFormatMarker(dir); // v2 — the 2.0.0 stamp

        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("mig-marker", dir.toString(), 64);
        try {
            final Properties meta = new Properties();
            try (final InputStream in = Files.newInputStream(dir.resolve(".xdstorage.meta"))) {
                meta.load(in);
            }
            assertEquals("3", meta.getProperty("formatVersion"), "маркер переписан v2 → v3 после миграции");
        } finally {
            storage.shutdown();
        }

        // a brand-new folder is created straight at v3
        final Path fresh = tempDir.resolve("fresh-v3-db");
        final IXdFileStorage freshStorage = XdStorageProvider.newOrGetFileStorage("mig-fresh", fresh.toString(), 64);
        try {
            final Properties freshMeta = new Properties();
            try (final InputStream in = Files.newInputStream(fresh.resolve(".xdstorage.meta"))) {
                freshMeta.load(in);
            }
            assertEquals("3", freshMeta.getProperty("formatVersion"), "новая папка: v3 при создании");
        } finally {
            freshStorage.shutdown();
        }
    }

    private void writeFormatMarker(final Path dir) throws IOException {
        final Path meta = dir.resolve(".xdstorage.meta");
        // Properties format: key=value (no quotes around values)
        final String metaContent = "formatVersion=2\n";
        Files.write(meta, metaContent.getBytes());
    }

    private void deleteQuietly(final Path dir) {
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder())
                .forEach(p -> { try { Files.delete(p); } catch (IOException ignored) {} });
        } catch (IOException ignored) {}
    }
}
