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
import io.github.xdstorage.IndexVerifyReport;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Пин E11 (docs/tasks/2.3.0/08): {@code verifySearchIndex(Class, index)} — ЧТЕНИЕ без
 * записей, отчёт расхождений записи-против-записей индекса. Две формы урона:
 * <ul>
 *   <li><b>stale</b> — entry без записи (файл записи удалён руками, дерево держит
 *   entry): отчёт называет id;</li>
 *   <li><b>missing</b> — запись без entry (деревья срезаны при закрытом хранилище,
 *   новые записи сохранились — свежие деревья держат только новые): отчёт называет
 *   старые id.</li>
 * </ul>
 * Раньше обе формы были невидимы: verify() проверял файлы, inspect — счётчики
 * классов, а расхождение «запись ↔ entry» не сравнивалось никем (E12-a закрыл
 * класс-левел, E11 — по-записный).
 */
@DisplayName("E11: verifySearchIndex names the divergences per record")
public class XdStorageVerifyIndexPinTest {

    @TempDir
    Path temp;

    private IXdFileStorage seeded() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("verify-pin-"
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

    @Test
    @DisplayName("запись удалена из фрагмента, entry жива — verify кладёт id в stale[]")
    public void theRecordlessEntryLandsInStale() throws Exception {
        final IXdFileStorage storage = seeded();
        try {
            storage.shutdown();
            // the record 'b' loses its object block (the fragment holds the batch — the
            // per-record surgery); the index tree still lists it
            assertTrue(dropBlockContaining(folder().resolve("data/LsAccountClassHash"),
                    "value: 'b'") >= 1, "the fixture: the b-record block dropped");

            final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage("verify-pin-stale",
                    folder().toString(), XdStorageConfig.builder().build());
            try {
                final IndexVerifyReport report = reopened.verifySearchIndex(LsAccountClassHash.class,
                        "ls_cls_hash_bucket");
                assertEquals(3L, report.getEntries(), "the tree holds all three entries");
                assertEquals(2L, report.getRecords(), "the storage serves two records");
                assertEquals(java.util.Arrays.asList("b"), report.getStale(),
                        "the recordless entry is named in stale[]");
                assertTrue(report.getMissing().isEmpty(), "no missing records in this shape");
                assertTrue(!report.isInParity(), "the divergent shape is not in parity");
            } finally {
                reopened.shutdown();
            }
        } finally {
            // closed above
        }
    }

    @Test
    @DisplayName("search-дерево пересоздано пустым, записи живы — verify кладёт их id в missing[]")
    public void theEntrylessRecordsLandInMissing() throws Exception {
        final Path folder = temp.resolve("db");
        final IXdFileStorage storage = seeded();
        try {
            storage.shutdown();
            // ONLY the search tree's header dies (the key tree stays): the index resource
            // recreates the search tree EMPTY on the next write — the old records are
            // served by the storage but hold no entries in the fresh tree
            final File btreeDir = new File(folder.toString(), "indexes/XdStorageBTree");
            for (final File head : btreeDir.listFiles((dir, name) -> name.startsWith(
                    "XdStorageBTree-LsAccountClassHash-ls_cls_hash_bucket"))) {
                Files.delete(head.toPath());
            }

            final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage("verify-pin-missing",
                    folder.toString(), XdStorageConfig.builder().build());
            try {
                final IndexVerifyReport report = reopened.verifySearchIndex(LsAccountClassHash.class,
                        "ls_cls_hash_bucket");
                assertEquals(3L, report.getRecords(), "a, b, c are served by the storage");
                assertEquals(0L, report.getEntries(), "the trees are gone — zero entries");
                assertTrue(report.getMissing().contains("a") && report.getMissing().contains("b")
                        && report.getMissing().contains("c"),
                        "the old records are named in missing[]: " + report.getMissing());
                assertTrue(report.getStale().isEmpty(), "no stale entries in this shape");

                // AND the public repair: the rebuild closes the gap
                reopened.rebuildSearchIndex(LsAccountClassHash.class, "ls_cls_hash_bucket");
                final IndexVerifyReport after = reopened.verifySearchIndex(LsAccountClassHash.class,
                        "ls_cls_hash_bucket");
                assertTrue(after.isInParity(), "after the rebuild the index is in parity: " + after);
                assertEquals(3L, after.getEntries(), "all three records indexed");
            } finally {
                reopened.shutdown();
            }
        } finally {
            // closed above
        }
    }

    private Path folder() {
        return temp.resolve("db");
    }

    /** Drops the yaml block (from the nearest - item:/- object: line) containing the marker. */
    private static int dropBlockContaining(final Path dir, final String marker) throws Exception {
        int dropped = 0;
        try (java.util.stream.Stream<Path> walk = Files.walk(dir)) {
            final List<Path> yamlFiles = walk.filter(f -> f.toString().endsWith(".yaml"))
                        .collect(java.util.stream.Collectors.toList());
                for (final Path file : yamlFiles) {
                final List<String> lines = Files.readAllLines(file);
                int hit = -1;
                for (int i = 0; i < lines.size(); ++i) {
                    if (lines.get(i).contains(marker)) {
                        hit = i;
                        break;
                    }
                }
                if (hit < 0) {
                    continue;
                }
                int start = hit;
                while (start >= 0 && !lines.get(start).trim().startsWith("- item:")
                        && !lines.get(start).trim().startsWith("- object:")) {
                    --start;
                }
                if (start < 0) {
                    continue;
                }
                final String indent = lines.get(start).substring(0,
                        lines.get(start).indexOf(lines.get(start).trim()));
                int end = start + 1;
                while (end < lines.size()) {
                    final String trimmed = lines.get(end).trim();
                    final String lineIndent = lines.get(end).substring(0,
                            lines.get(end).indexOf(lines.get(end).trim()));
                    if ((trimmed.startsWith("- item:") || trimmed.startsWith("- object:"))
                            && lineIndent.equals(indent)) {
                        break;
                    }
                    if (trimmed.contains("# xdstorage-eof")) {
                        break;
                    }
                    ++end;
                }
                lines.subList(start, end).clear();
                Files.write(file, lines);
                ++dropped;
            }
        }
        return dropped;
    }
}
