/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.xdstorage.idgeneration;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE ID-ALLOCATOR BLOCK-OVERFLOW PINS (the storage-engineer's report, 2026-12-17):
 * the import-data (and any app-set-id path) bypasses the Hi-Lo counter bookkeeping —
 * the counter record stays absent while the ids 1..N are occupied. The first
 * AUTO-id save then proposes the occupied ids from the block start and fails with
 * «id X is exists» FOREVER (the block-full = the hard wall; the memory:
 * MemoryEntry=412, TaskEntry=175, TaskLink=327 = ALL blocked).
 *
 * THE CONTRACT (the maintainer's spec):
 * 1. the auto-id = the next FREE id in the block; the occupied = skipped;
 * 2. the block exhausted → the next block (101, 201, ...);
 * 3. the passed id = honored (the tools layer).
 */
@DisplayName("ID-аллокатор: перетекание блока и обход занятых")
public class XdStorageIdBlockOverflowTest {

    @TempDir
    Path temp;

    /** The Long-id fixture: the import-shape (the app-set ids, no counter record). */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class LongNote {
        @XdStorageObjectId
        private Long id;
        private String slug;

        public LongNote() {
        }

        public LongNote(final Long id, final String slug) {
            this.id = id;
            this.slug = slug;
        }

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getSlug() { return slug; }
        public void setSlug(final String slug) { this.slug = slug; }
    }

    @Test
    @DisplayName("авто-id: занятые 1..N обходятся, выделяется свободный")
    public void autoIdSkipsOccupied() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "idov-" + System.nanoTime(), temp.resolve("db").toString(),
                XdStorageConfig.builder().build());
        try {
            // the import-shape: the app-set ids 1..3 (no Hi-Lo counter record!)
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new LongNote(1L, "a"));
            storage.save(new LongNote(2L, "b"));
            storage.save(new LongNote(3L, "c"));
            storage.commitTransaction(tx);

            // the AUTO-id save: the allocator must skip 1..3 (the occupied) and land free
            final IXdStorageTransaction tx2 = storage.beginTransaction();
            final LongNote fresh = new LongNote();
            fresh.setSlug("fresh");
            storage.save(fresh);
            storage.commitTransaction(tx2);

            assertNotNull(fresh.getId(), "the auto id allocated");
            assertTrue(fresh.getId() != 1 && fresh.getId() != 2 && fresh.getId() != 3,
                    "the allocated id skips the occupied: got " + fresh.getId());

            // the allocated note = loadable (no exists-exception shadow)
            final IXdStorageTransaction readTx = storage.beginTransaction();
            final LongNote loaded = storage.load(LongNote.class, fresh.getId(), readTx);
            storage.rollbackTransaction(readTx);
            assertEquals("fresh", loaded.getSlug(), "the allocated note loadable");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("авто-id: блок 1..100 заполнен → перетекает в следующий блок")
    public void autoIdOverflowsToNextBlock() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "idof-" + System.nanoTime(), temp.resolve("db").toString(),
                XdStorageConfig.builder().build());
        try {
            // the block 1..100 occupied (the import-shape, 100 records)
            final IXdStorageTransaction tx = storage.beginTransaction();
            for (long i = 1; i <= 100; i++) {
                storage.save(new LongNote(i, "n" + i));
            }
            storage.commitTransaction(tx);

            // the AUTO-id: the block full → the next block (101+)
            final IXdStorageTransaction tx2 = storage.beginTransaction();
            final LongNote fresh = new LongNote();
            fresh.setSlug("overflow");
            storage.save(fresh);
            storage.commitTransaction(tx2);

            assertNotNull(fresh.getId());
            assertTrue(fresh.getId() >= 101,
                    "the block exhausted → the next block: got " + fresh.getId());
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("auto-id после overflow: следующий free в новом блоке")
    public void secondAutoAfterOverflow() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "idso-" + System.nanoTime(), temp.resolve("db").toString(),
                XdStorageConfig.builder().build());
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            for (long i = 1; i <= 100; i++) {
                storage.save(new LongNote(i, "n" + i));
            }
            storage.commitTransaction(tx);

            final IXdStorageTransaction tx2 = storage.beginTransaction();
            final LongNote first = new LongNote();
            first.setSlug("f1");
            storage.save(first);
            final LongNote second = new LongNote();
            second.setSlug("f2");
            storage.save(second);
            storage.commitTransaction(tx2);

            assertTrue(first.getId() >= 101);
            assertEquals(first.getId() + 1, second.getId(),
                    "the sequential continuation in the new block");
        } finally {
            storage.shutdown();
        }
    }
}
