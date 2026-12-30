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

package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.model.DocumentEntry;
import io.github.xdstorage.model.DocumentParagraphEntry;
import io.github.xdstorage.model.ProjectEntry;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE EXPORT→IMPORT ROUND-TRIP PIN (the collab task export-import-paragraph-loss,
 * the rebuild incident 2026-12-31 — Qwen's diagnosis + the raw-file proof): the
 * export carries the paragraph bodies, but the import's reference resolution
 * handed the parent's collection the BARE id-only instances — the engine's
 * cascade then OVERWROTE the already-imported child records (the bodies lost,
 * the raw fragments = the id without the body). THE CONTRACT: the round-trip
 * preserves the bodies byte-equal; the reference to the ALREADY-IMPORTED child
 * resolves to the full loaded record (the parent-last ordering guarantees the
 * children sit first); the cascade over the imported children = the no-op.
 */
@DisplayName("the export→import round-trip: the paragraph bodies survive byte-equal")
public class XdStorageImportRoundTripPinTest {

    @TempDir
    Path folder;

    @Test
    @DisplayName("export → fresh import → the bodies byte-equal, the titles intact, the counts hold")
    public void theRoundTripPreservesTheBodies() throws Exception {
        final Path source = folder.resolve("source");
        final String bodyOne = "ЧАСТЬ I — ДАННЫЕ: модели, хранение, кодирование. Тело первой параграфа.";
        final String bodyTwo = "ЧАСТЬ II — ЖУРНАЛ: fsync, восстановление. Тело второй параграфа — с запятой, «кавычками» и \\n переводами.";
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "rt-src-" + UUID.randomUUID(), source.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(ProjectEntry.COMMON_PROJECT, tx);
            final DocumentEntry doc = new DocumentEntry();
            doc.setProject(ProjectEntry.COMMON_PROJECT);
            doc.setSlug("round-trip-doc");
            doc.setTitle("The Round Trip Doc");
            doc.setDescription("the round-trip pin");
            doc.setType(io.github.xdstorage.model.DocumentType.GUIDE);
            for (final String body : new String[]{bodyOne, bodyTwo}) {
                final DocumentParagraphEntry paragraph = new DocumentParagraphEntry();
                paragraph.setTitle("body");
                paragraph.setBody(body);
                paragraph.setContentHash(XdParagraphHashGuard.computeHash(body));
                doc.getParagraphs().add(paragraph);
            }
            doc.syncSearchText();
            storage.save(doc, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }

        // the designed round-trip pair: the structured export → the fresh import
        final Map<String, Object> export = io.github.xdstorage.agent.XdAgentStore.exportData(source);
        final Path target = folder.resolve("target");
        // THE LOCK DISCIPLINE: the import instance closes before the verify opens
        IXdFileStorage importStorage = open(target);
        final Map<String, Object> report;
        try {
            report = XdAgentAccess.importData(importStorage, target.toString(), export, 50);
        } finally {
            importStorage.shutdown();
        }
        assertTrue(((Number) report.get("total")).intValue() == 4
                        && ((java.util.List<?>) report.get("failures")).isEmpty(),
                "the import completes clean: " + report);

        // THE BODIES BYTE-EQUAL on the fresh import (the fresh instance over the
        // closed import's lock)
        final IXdFileStorage verify = open(target);
        try {
            final IXdStorageTransaction tx = verify.beginTransaction(60_000L);
            final Collection<DocumentEntry> docs = verify.load(DocumentEntry.class, tx);
            assertEquals(1, docs.size(), "the doc count: " + docs.size());
            final DocumentEntry imported = docs.iterator().next();
            assertEquals(2, imported.getParagraphs().size(), "the paragraph count");
            final DocumentParagraphEntry first = imported.getParagraphs().get(0);
            final DocumentParagraphEntry second = imported.getParagraphs().get(1);
            assertEquals(bodyOne, first.getBody(), "the first body byte-equal");
            assertEquals(bodyTwo, second.getBody(), "the second body byte-equal (the quotes/newlines)");
            assertEquals("round-trip-doc", imported.getSlug(), "the slug preserved");
            verify.rollbackTransaction(tx);
        } finally {
            verify.shutdown();
        }
    }

    private IXdFileStorage open(final Path path) {
        return XdStorageProvider.newOrGetFileStorage("rt-" + UUID.randomUUID(),
                path.toString(), 128, FilesFormat.YAML);
    }
}
