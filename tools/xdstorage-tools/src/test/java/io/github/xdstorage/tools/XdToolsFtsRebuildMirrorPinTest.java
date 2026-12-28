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
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE FTS-REBUILD MIRROR PIN (the senior-java live finding 2026-12-28): the
 * rebuild must heal BOTH wounds, not one. (1) The status count — the delta's
 * own postings survive their update tombstones (the engine side; the count
 * read documents=0 while the search answered). (2) The searchText mirror —
 * the rebuild re-runs the entity's syncSearchText() before the re-embed, so
 * the bodies restored AFTER the last mirror sync become body-searchable (the
 * stale mirrors kept the body words missing).
 */
@DisplayName("fts-rebuild: the mirror resync + the honest status count")
public class XdToolsFtsRebuildMirrorPinTest {

    @TempDir
    Path folder;

    @Test
    @DisplayName("the rebuild re-syncs the stale mirrors and the status counts the delta docs")
    public void rebuildHealsStaleMirrorsAndCount() throws Exception {
        final Path db = folder.resolve("fts-pin");

        // THE WOUND SEEDING (the historical shapes):
        // doc-a = the no-mirror create (the old docWrite path lost the call);
        // doc-b = the stale mirror (synced once, the body appended after — the
        // import path never re-syncs). Both = the body words missing from the FTS.
        IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "fts-pin-1", db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            s.save(ProjectEntry.COMMON_PROJECT, tx);
            s.commitTransaction(tx);

            final IXdStorageTransaction wtx = s.beginTransaction(60_000L);
            final DocumentEntry a = new DocumentEntry();
            a.setProject(ProjectEntry.COMMON_PROJECT);
            a.setSlug("doc-a");
            a.setTitle("doc-a");
            a.setDescription("the first probe");
            a.setLabels(new ArrayList<>(java.util.Arrays.asList("pin")));
            a.getParagraphs().add(paragraph("флотилия уходит в море на рассвете"));
            a.setSearchText(null);   // the no-mirror create shape
            s.save(a, wtx);

            final DocumentEntry b = new DocumentEntry();
            b.setProject(ProjectEntry.COMMON_PROJECT);
            b.setSlug("doc-b");
            b.setTitle("doc-b");
            b.setDescription("the second probe");
            b.setLabels(new ArrayList<>(java.util.Arrays.asList("pin")));
            b.syncSearchText();   // the mirror synced BEFORE the body landed
            b.getParagraphs().add(paragraph("манускрипт лежит в библиотеке"));
            s.save(b, wtx);
            s.commitTransaction(wtx);

            // THE PRE-STATE: the body words do not answer (the mirrors are
            // null/stale — the engine indexed exactly that)
            final IXdStorageTransaction qtx = s.beginTransaction(60_000L);
            assertEquals(0, s.find(DocumentEntry.class, null, "флотилия", 10, false, qtx).size(),
                    "the no-mirror body word missing before the rebuild");
            assertEquals(0, s.find(DocumentEntry.class, null, "манускрипт", 10, false, qtx).size(),
                    "the stale-mirror body word missing before the rebuild");
            qtx.rollback();
        } finally {
            s.shutdown();
        }

        // THE REBUILD (the maintenance pass; the exclusive lock honored — the
        // seeding instance is closed)
        final int code = new XdToolsCli().run(new String[]{"fts-rebuild", db.toString()});
        assertEquals(0, code, "the rebuild exit contract");

        // THE POST-STATE: the mirrors re-synced from the live paragraph children,
        // the re-embed indexed them, the status counts both documents
        final IXdFileStorage s2 = XdStorageProvider.newOrGetFileStorage(
                "fts-pin-2", db.toString(), 128, FilesFormat.YAML);
        try {
            assertEquals(2, s2.fullTextStatus(DocumentEntry.class).getDocumentCount(),
                    "the status counts the delta docs the updates tombstoned");

            final IXdStorageTransaction qtx = s2.beginTransaction(60_000L);
            assertEquals(1, s2.find(DocumentEntry.class, null, "флотилия", 10, false, qtx).size(),
                    "the no-mirror doc's body word answers after the rebuild");
            assertEquals(1, s2.find(DocumentEntry.class, null, "манускрипт", 10, false, qtx).size(),
                    "the stale-mirror doc's body word answers after the rebuild");
            qtx.rollback();

            // THE MIRROR ON THE RECORD: the stored searchText now carries the body
            final IXdStorageTransaction rtx = s2.beginTransaction(60_000L);
            DocumentEntry loaded = null;
            for (final Object record : s2.load(DocumentEntry.class, rtx)) {
                final DocumentEntry d = (DocumentEntry) record;
                if ("doc-a".equals(d.getSlug())) {
                    loaded = d;
                }
            }
            rtx.rollback();
            assertTrue(loaded.getSearchText() != null
                            && loaded.getSearchText().contains("флотилия"),
                    "the mirror rebuilt from the description + the paragraph bodies");
        } finally {
            s2.shutdown();
        }
    }

    @Test
    @DisplayName("doc-update keeps the mirror fresh (the regression guard)")
    public void docUpdateMirrorPersists() throws Exception {
        final Path db = folder.resolve("du-pin");
        IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "du-1", db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            s.save(ProjectEntry.COMMON_PROJECT, tx);
            final DocumentEntry d = new DocumentEntry();
            d.setProject(ProjectEntry.COMMON_PROJECT);
            d.setSlug("du-doc");
            d.setTitle("du-doc");
            d.setDescription("the update probe");
            d.getParagraphs().add(paragraph("исходное тело с маяком"));
            d.syncSearchText();
            s.save(d, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }

        // THE GUARD: doc-update appends to the last paragraph and re-syncs the
        // mirror on the loaded (wrapper) record — the append must become
        // searchable. The path stays healthy ONLY while the unconditional
        // getParagraphs() before the sync resolves the lazy collection state
        // (the fts-rebuild round 2026-12-28: the same sync WITHOUT a prior
        // getter call rebuilt the mirror body-less — the walk-load hands the
        // lazy shape).
        final IXdFileStorage s2 = XdStorageProvider.newOrGetFileStorage(
                "du-2", db.toString(), 128, FilesFormat.YAML);
        try {
            XdKbOps.docUpdate(s2, db.toString(), "du-doc", "дополнение-слово в конце", null);
        } finally {
            s2.shutdown();
        }

        final IXdFileStorage s3 = XdStorageProvider.newOrGetFileStorage(
                "du-3", db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction qtx = s3.beginTransaction(60_000L);
            assertEquals(1, s3.find(DocumentEntry.class, null, "дополнение-слово", 10, false, qtx).size(),
                    "the appended body answers from the re-synced mirror");
            assertEquals(1, s3.find(DocumentEntry.class, null, "маяк", 10, false, qtx).size(),
                    "the original body stays searchable");
            qtx.rollback();

            // THE MIRROR ON THE RECORD: the persisted searchText carries the append
            final IXdStorageTransaction rtx = s3.beginTransaction(60_000L);
            DocumentEntry loaded = null;
            for (final Object record : s3.load(DocumentEntry.class, rtx)) {
                final DocumentEntry d = (DocumentEntry) record;
                if ("du-doc".equals(d.getSlug())) {
                    loaded = d;
                }
            }
            rtx.rollback();
            assertTrue(loaded != null && loaded.getSearchText() != null
                            && loaded.getSearchText().contains("дополнение-слово"),
                    "the mirror write landed on the persisted copy");
        } finally {
            s3.shutdown();
        }
    }

    private DocumentParagraphEntry paragraph(final String body) {
        final DocumentParagraphEntry p = new DocumentParagraphEntry();
        p.setTitle("body");
        p.setBody(body);
        return p;
    }
}
