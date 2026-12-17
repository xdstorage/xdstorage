/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.xdstorage.transaction;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 54-FASTDURABLE pins: the JOURNAL mode (durableJournal=true, the new default) =
 * the COMMITTED marker fsynced while the resource files ride the atomic renames
 * without their own fsync — the ONE fdatasync barrier per commit, the crash =
 * the REDO-only replay (the tx-journal = the truth, the bases = the derived
 * cache). The pins: the config-semantics matrix, the marker-present-immediately,
 * the REDO parity across the truncation windows (the CrashWindow mechanics in
 * the JOURNAL config), the FULL parity.
 */
@DisplayName("54-FASTDURABLE: журнал-барьер вместо per-file fsync")
public class XdStorageFastDurablePinTest {

    @TempDir
    Path temp;

    private Path journalFile(final Path db) {
        return db.resolve("journal").resolve("tx-journal-v2.log");
    }

    @Test
    @DisplayName("семантика режимов: OFF/JOURNAL/FULL матрица флагов")
    public void configSemanticsMatrix() {
        final XdStorageConfig off = XdStorageConfig.builder()
                .durableWrites(false).durableJournal(false).build();
        final XdStorageConfig journal = XdStorageConfig.builder()
                .durableWrites(false).durableJournal(true).build();
        final XdStorageConfig full = XdStorageConfig.builder()
                .durableWrites(true).build();

        assertFalse(off.isJournalFsync(), "OFF: no journal fsync");
        assertFalse(off.isResourceFsync(), "OFF: no resource fsync");

        assertTrue(journal.isJournalFsync(), "JOURNAL: the marker fsynced");
        assertFalse(journal.isResourceFsync(), "JOURNAL: the resource files = the renames only");

        assertTrue(full.isJournalFsync(), "FULL: the journal fsynced");
        assertTrue(full.isResourceFsync(), "FULL: the per-file fsync");
    }

    @Test
    @DisplayName("JOURNAL-дефолт: маркер COMMITTED в файле сразу после commit (без close)")
    public void markerDurableImmediately() throws Exception {
        final Path db = temp.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "fd-" + System.nanoTime(), db.toString(),
                XdStorageConfig.builder().durableJournal(true).build());
        final IXdStorageTransaction tx = storage.beginTransaction();
        storage.save(new FastNote("n-1", "журнал"));
        storage.commitTransaction(tx);

        // NO shutdown: the journal file = already carries the COMMITTED line
        final List<String> lines = Files.readAllLines(journalFile(db));
        assertTrue(lines.stream().anyMatch(l -> l.startsWith("C ")),
                "the COMMITTED marker = in the journal file immediately");
        storage.shutdown();
    }

    @Test
    @DisplayName("JOURNAL REDO-parity: журнал без маркера = базы консистентны; с маркером = запись жива")
    public void redoParityAcrossWindows() throws Exception {
        final Path db = temp.resolve("db");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "fd-w-" + System.nanoTime(), db.toString(),
                XdStorageConfig.builder().durableJournal(true).build());
        final IXdStorageTransaction tx = storage.beginTransaction();
        storage.save(new FastNote("1", "seeded"));
        storage.save(new FastNote("2", "post-seed"));
        storage.commitTransaction(tx);
        storage.shutdown();

        // W2-style: the journal truncated to the header (nothing durable) — the
        // BASE FILES survive (the atomic renames), the records stay loadable
        final Path journal = journalFile(db);
        Files.write(journal, ("XDJ v2\r\n").getBytes());
        storage = XdStorageProvider.newOrGetFileStorage(
                "fd-w2-" + System.nanoTime(), db.toString(),
                XdStorageConfig.builder().durableJournal(true).build());
        final IXdStorageTransaction rt = storage.beginTransaction();
        assertEquals("seeded", storage.load(FastNote.class, "1", rt).getSlug(),
                "the base files survive the journal loss");
        storage.rollbackTransaction(rt);
        storage.shutdown();

        // W3-style: the fresh base, the record committed, the marker durable →
        // the record survives the reopen (the REDO/committed path)
        final Path db2 = temp.resolve("db2");
        storage = XdStorageProvider.newOrGetFileStorage(
                "fd-w3-" + System.nanoTime(), db2.toString(),
                XdStorageConfig.builder().durableJournal(true).build());
        final IXdStorageTransaction tx2 = storage.beginTransaction();
        storage.save(new FastNote("11", "redo-me"));
        storage.commitTransaction(tx2);
        storage.shutdown();
        storage = XdStorageProvider.newOrGetFileStorage(
                "fd-w3b-" + System.nanoTime(), db2.toString(),
                XdStorageConfig.builder().durableJournal(true).build());
        final IXdStorageTransaction rt2 = storage.beginTransaction();
        final FastNote redone = storage.load(FastNote.class, "11", rt2);
        storage.rollbackTransaction(rt2);
        assertNotNull(redone, "the COMMITTED-durable record survives the reopen");
        assertEquals("redo-me", redone.getSlug());
        storage.shutdown();
    }

    @Test
    @DisplayName("FULL-parity: durableWrites=true = маркер + запись живы (не регрессировал)")
    public void fullModeUnregressed() throws Exception {
        final Path db = temp.resolve("db");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "fd-full-" + System.nanoTime(), db.toString(),
                XdStorageConfig.builder().durableWrites(true).build());
        final IXdStorageTransaction tx = storage.beginTransaction();
        storage.save(new FastNote("1", "full-note"));
        storage.commitTransaction(tx);

        final List<String> lines = Files.readAllLines(journalFile(db));
        assertTrue(lines.stream().anyMatch(l -> l.startsWith("C ")), "the FULL marker present");
        storage.shutdown();

        final IXdFileStorage s2 = XdStorageProvider.newOrGetFileStorage(
                "fd-full2-" + System.nanoTime(), db.toString(),
                XdStorageConfig.builder().durableWrites(true).build());
        final IXdStorageTransaction rt = s2.beginTransaction();
        assertEquals("full-note", s2.load(FastNote.class, "1", rt).getSlug());
        s2.rollbackTransaction(rt);
        s2.shutdown();
    }

    /** The minimal String-id fixture (the import-shape: the app-set ids). */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class FastNote {
        @XdStorageObjectId
        private String id;
        private String slug;

        public FastNote() {
        }

        public FastNote(final String id, final String slug) {
            this.id = id;
            this.slug = slug;
        }

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getSlug() { return slug; }
        public void setSlug(final String slug) { this.slug = slug; }
    }
}
