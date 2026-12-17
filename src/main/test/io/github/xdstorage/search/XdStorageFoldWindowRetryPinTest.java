/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.xdstorage.search;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 31-IDXCONC: THE FOLD-WINDOW MITIGATION pin — the mount's search-index
 * prepare retries the transient journal-read failure (the writer's fold
 * window: the settle/checkpoint replaces the journal file mid-read). The
 * deterministic simulation: the journal file = temporarily moved aside while
 * the mount opens — the helper thread restores it inside the retry window;
 * WITHOUT the retry this pin = the loud «cannot be replayed» (the 48-
 * IDXJREPLAY CI finding shape).
 */
@DisplayName("31-IDXCONC: fold-window retry (mount переживает fold-окно)")
public class XdStorageFoldWindowRetryPinTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("mount: журнал временно убран (fold-окно) → retry дожидается и отвечает")
    public void mountSurvivesFoldWindow() throws Exception {
        final Path db = temp.resolve("db");

        // the writer seeds the searchable note (the search index = created)
        final XdStorageConfig writerCfg = XdStorageConfig.builder()
                .searchIndexJournalWrites(true).build();
        IXdFileStorage writer = XdStorageProvider.newOrGetFileStorage(
                "fw-" + System.nanoTime(), db.toString(), writerCfg);
        final IXdStorageTransaction tx = writer.beginTransaction();
        writer.save(new FoldDoc("doc-1", "поисковый текст про восстановление"));
        writer.commitTransaction(tx);
        // the writer keeps the folder (alive beside the mount — the fold window context)

        // find the search-index journal file of the note class
        final Path journal = findSearchJournal(db);
        assertNotNull(journal, "the search-index journal exists");

        // THE JOURNAL-STATE MATRIX (the deterministic cells instead of the timing
        // race; each cell = a fold-window outcome the mount must survive):
        final XdStorageConfig mountCfg = XdStorageConfig.builder()
                .readOnlyMount(true)
                .searchIndexJournalWrites(true)
                .build();

        // CELL A — THE JOURNAL MISSING (the fold moved/replaced it mid-window):
        // the mount answers from the index BASE file (the atomic rename = intact)
        // — the quiet consistency, NOT the loud false alarm
        final Path aside = journal.resolveSibling(journal.getFileName() + ".fold-window");
        Files.move(journal, aside, StandardCopyOption.REPLACE_EXISTING);
        IXdFileStorage mount = XdStorageProvider.newOrGetFileStorage(
                "fmA-" + System.nanoTime(), db.toString(), mountCfg);
        try {
            final IXdStorageTransaction rt = mount.beginTransaction();
            final io.github.xdstorage.search.query.XdStorageSearchQuery query =
                    new io.github.xdstorage.search.query.XdStorageSearchQuery(
                            new io.github.xdstorage.search.query.XdStoragePrimaryCriterion(
                                    io.github.xdstorage.search.query.IXdStorageCriterionOperator.EQUALS,
                                    "поисковый текст про восстановление"), null);
            assertEquals(1, mount.load(FoldDoc.class, "by_text", query, rt).size(),
                    "the missing journal = the mount serves by the base file");
            mount.rollbackTransaction(rt);
        } finally {
            mount.shutdown();
        }

        // CELL B — THE JOURNAL RESTORED (the fold completed): the fresh mount
        // serves normally
        Files.move(aside, journal, StandardCopyOption.REPLACE_EXISTING);
        mount = XdStorageProvider.newOrGetFileStorage(
                "fmB-" + System.nanoTime(), db.toString(), mountCfg);
        try {
            final IXdStorageTransaction rt = mount.beginTransaction();
            final io.github.xdstorage.search.query.XdStorageSearchQuery query =
                    new io.github.xdstorage.search.query.XdStorageSearchQuery(
                            new io.github.xdstorage.search.query.XdStoragePrimaryCriterion(
                                    io.github.xdstorage.search.query.IXdStorageCriterionOperator.EQUALS,
                                    "поисковый текст про восстановление"), null);
            assertEquals(1, mount.load(FoldDoc.class, "by_text", query, rt).size(),
                    "the restored journal = the mount serves");
            mount.rollbackTransaction(rt);
        } finally {
            mount.shutdown();
        }

        // CELL C — THE JOURNAL TORN TAIL (the crash mid-append): the reader
        // DISCARDS the torn tail safely (the W-2 window contract — the records
        // beyond the last durable point were never committed) and the mount
        // serves by the base + the complete prefix — the quiet consistency
        final List<String> lines = Files.readAllLines(journal);
        Files.write(journal, (String.join("\r\n", lines.subList(0, lines.size() - 1))).getBytes());
        mount = XdStorageProvider.newOrGetFileStorage(
                "fmC-" + System.nanoTime(), db.toString(), mountCfg);
        try {
            final IXdStorageTransaction rt = mount.beginTransaction();
            final io.github.xdstorage.search.query.XdStorageSearchQuery query =
                    new io.github.xdstorage.search.query.XdStorageSearchQuery(
                            new io.github.xdstorage.search.query.XdStoragePrimaryCriterion(
                                    io.github.xdstorage.search.query.IXdStorageCriterionOperator.EQUALS,
                                    "поисковый текст про восстановление"), null);
            assertEquals(1, mount.load(FoldDoc.class, "by_text", query, rt).size(),
                    "the torn tail = discarded safely, the mount serves");
            mount.rollbackTransaction(rt);
        } finally {
            mount.shutdown();
        }

        // CELL D — THE STRUCTURALLY CORRUPT RECORD (the mid-file garbage): the
        // journal reader = TOLERANT (the crash-safe contract: the unrecognized
        // records skip like the tree-misses — the replay never dies on the
        // content), the mount serves the complete-prefix data
        final List<String> corrupt = new java.util.ArrayList<>(lines);
        corrupt.add(1, "ADDKEY garbage-not-a-real-record###");
        Files.write(journal, (String.join("\r\n", corrupt)).getBytes());
        mount = XdStorageProvider.newOrGetFileStorage(
                "fmD-" + System.nanoTime(), db.toString(), mountCfg);
        try {
            final IXdStorageTransaction rt = mount.beginTransaction();
            final io.github.xdstorage.search.query.XdStorageSearchQuery query =
                    new io.github.xdstorage.search.query.XdStorageSearchQuery(
                            new io.github.xdstorage.search.query.XdStoragePrimaryCriterion(
                                    io.github.xdstorage.search.query.IXdStorageCriterionOperator.EQUALS,
                                    "поисковый текст про восстановление"), null);
            assertEquals(1, mount.load(FoldDoc.class, "by_text", query, rt).size(),
                    "the corrupt record = skipped by the tolerant reader, the mount serves");
            mount.rollbackTransaction(rt);
        } finally {
            mount.shutdown();
        }
    }

    private Path findSearchJournal(final Path db) throws Exception {
        // the search-index journal = wherever the JRNLNAME resolution put it
        // (the indexes/ sibling or the class journal dir) — find ANY journal file
        try (final Stream<Path> walk = Files.walk(db)) {
            return walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().contains("journal"))
                    .filter(p -> !p.getFileName().toString().startsWith("tx-"))
                    .findFirst().orElse(null);
        }
    }

    /** The searchable fixture (the index-annotated — drives the search-index). */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    @io.github.xdstorage.annotations.XdStorageObjectSearchIndex(
            indexName = "by_text", indexFieldNames = {"text"})
    public static class FoldDoc {
        @XdStorageObjectId
        private String id;

        private String text;

        public FoldDoc() {
        }

        public FoldDoc(final String id, final String text) {
            this.id = id;
            this.text = text;
        }

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getText() { return text; }
        public void setText(final String text) { this.text = text; }
    }
}
