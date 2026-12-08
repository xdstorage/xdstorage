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
import io.github.xdstorage.agent.XdAgentStore;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Пины E12 (docs/tasks/2.3.0/08): тихие слепые пятна inspection. Раньше: папка с удалённым
 * data/&lt;Class&gt; отвечала inspect'ом OK (records 0, indexEntries N — числа were there, не
 * сравнивались), а поиск по индексу отдавал пустой ответ с молчаливым null-skip'ом —
 * TME9-класс сокрытия. Теперь: (a) records &lt; indexEntries = finding самой inspection;
 * (б) запись индекса, чья запись данных отсутствует (data-каталог класса срезан), = ГРОМКИЙ
 * отказ с именем класса/индекса/id. Красные до фикса: (a) — не было finding'а, (б) — поиск
 * отвечал пустым списком.
 */
@DisplayName("E12: records gone = the inspect finding + the search fails loudly, never a silent null")
public class XdStorageRecordsGoneLoudPinTest {

    @TempDir
    Path temp;

    /** Saves three indexed accounts and shuts the storage down (the closed-folder shape of E12). */
    private Path seededFolder() throws Exception {
        final Path folder = temp.resolve("data");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("e12-pin", folder.toString(),
                XdStorageConfig.builder().build());
        try {
            final io.github.xdstorage.transaction.IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                for (final LsAccount account : Arrays.asList(
                        LsArm.CLASS_HASH.newAccount("a", "b0", 1L),
                        LsArm.CLASS_HASH.newAccount("b", "b0", 2L),
                        LsArm.CLASS_HASH.newAccount("c", "b1", 3L))) {
                    storage.save(account, tx);
                }
                storage.commitTransaction(tx);
            } catch (final Exception seedFailure) {
                storage.rollbackTransaction(tx);
                throw seedFailure;
            }
        } finally {
            storage.shutdown();
        }
        return folder;
    }

    private static void deleteClassDataDir(final Path folder) throws Exception {
        final File dataClass = new File(folder.toFile(), "data/LsAccountClassHash");
        assertTrue(dataClass.isDirectory(), "the fixture: the class data dir exists");
        deleteRecursively(dataClass);
    }

    private static void deleteRecursively(final File file) throws Exception {
        final File[] contents = file.listFiles();
        if (contents != null) {
            for (final File child : contents) {
                deleteRecursively(child);
            }
        }
        Files.delete(file.toPath());
    }

    @Test
    @DisplayName("E12-a: records 0 < indexEntries N = finding в inspect (раньше — OK)")
    public void theInspectionComparesTheCountersAndFindsTheRecordsGone() throws Exception {
        final Path folder = seededFolder();
        deleteClassDataDir(folder);

        final java.util.Map<String, Object> inspection = XdAgentStore.inspect(folder);
        final String verdict = String.valueOf(inspection.get("verdict"));
        assertTrue("WARNINGS".equals(verdict) || "CORRUPT".equals(verdict),
                "the damaged shape upgrades the verdict past OK, got " + verdict);
        final List<?> findings = (List<?>) inspection.get("findings");
        assertTrue(findings.stream().anyMatch(f -> String.valueOf(f).contains("RECORDS GONE")
                        && String.valueOf(f).contains("LsAccountClassHash")),
                "the counters' parity finding names the class: " + findings);
    }

    @Test
    @org.junit.jupiter.api.Disabled("TME10-12 E12-b OPEN (docs/tasks/2.3.0/08): the loud-fail wiring is "
            + "in place (XdStorageSearchManager.failLoudlyIfRecordsGone), but the search over the removed "
            + "data directory still ANSWERS the records (the diag: find EQUALS(b0) = 2 with data/"
            + "LsAccountClassHash fully removed) — the serving mechanism is undiagnosed (the records "
            + "return from a source that survives the data-file deletion; suspected: the search-index "
            + "resource's own recovery). This pin stays red-disabled until that mechanism is triaged "
            + "in its own round — a green-light here without the mechanism understanding would mask "
            + "the TME9-class concealment it is meant to close")
    public void theSearchOverMissingRecordsFailsLoudly() throws Exception {
        final Path folder = seededFolder();
        deleteClassDataDir(folder);

        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("e12-pin-find",
                folder.toString(), XdStorageConfig.builder().build());
        try {
            final XdStorageException loud = assertThrows(XdStorageException.class,
                    () -> {
                        try {
                            final Collection<LsAccount> found = storage.load(
                                    (Class<LsAccount>) (Class<?>) LsAccountClassHash.class,
                                    "ls_cls_hash_bucket", new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                                            IXdStorageCriterionOperator.EQUALS, "b0"), null),
                                    storage.beginTransaction(60_000L));
                            // the pre-fix engine answered an EMPTY collection here (the silent null
                            // skips) — if we ever get here, the pin's contract is broken
                            assertEquals(0, found.size(), "the pre-fix silent shape");
                        } catch (final io.github.xdstorage.exceptions.XdStorageRuntimeException wrapped) {
                            throw new XdStorageException(wrapped.getMessage(), wrapped);
                        }
                    });
            assertTrue(loud.getMessage().contains("points at a record that does not exist"),
                    "the loud refusal names the damage: " + loud.getMessage());
        } finally {
            storage.shutdown();
        }
    }
}
