/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.xdstorage.reliability;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.reliability.entities.RcFam;
import io.github.xdstorage.reliability.entities.RcKid;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 51-READCOMMIT: THE REPRO LADDER (the maintainer's task: «покопай и найди»).
 * The shapes of the read-only tx COMMIT over the lazy/AutoSave graph:
 *
 * S1 — the parent read alone (no children touch), commit;
 * S2 — the parent read + the LAZY children walked (the AutoSave loads fire),
 *      commit;
 * S3 — the children loaded DIRECTLY by id, commit;
 * S4 — THE WRITE IN THE READ-TX (the FTS-v2-era shape: the lazy-triggered
 *      getOrCreate saves something inside the read tx), commit.
 *
 * Each shape: seed → shutdown → reopen1 → [the shape] → COMMIT → shutdown →
 * reopen2 → THE INTEGRITY ASSERT (the parent + the children loadable, the
 * values intact). The rollback twin = the parity control.
 */
@DisplayName("51-READCOMMIT: лестница репро-форм read-COMMIT мины")
public class XdStorageReadCommitLazyGraphProbeTest {

    @TempDir
    Path temp;


    private IXdFileStorage open(final Path db, final String tag) {
        return XdStorageProvider.newOrGetFileStorage("rc51-" + tag + "-" + System.nanoTime(),
                db.toString(), XdStorageConfig.builder().build());
    }

    /** seed: the fam + the 2 kids, commit, close. */
    private void seed(final Path db) throws Exception {
        final IXdFileStorage s = open(db, "seed");
        try {
            final RcFam fam = new RcFam("fam-1");
            fam.getKids().add(new RcKid("kid-1", "первый"));
            fam.getKids().add(new RcKid("kid-2", "второй"));
            final IXdStorageTransaction tx = s.beginTransaction();
            s.save(fam);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }
    }

    /** reopen2: the integrity assert — the fam + both kids loadable, the values intact. */
    private void assertIntact(final Path db, final String tag) throws Exception {
        final IXdFileStorage s = open(db, tag);
        try {
            final IXdStorageTransaction tx = s.beginTransaction();
            final RcFam fam = s.load(RcFam.class, "fam-1", tx);
            assertNotNull(fam, tag + ": the fam lost");
            assertEquals(2, fam.getKids().size(), tag + ": the kids count");
            final RcKid k1 = s.load(RcKid.class, "kid-1", tx);
            final RcKid k2 = s.load(RcKid.class, "kid-2", tx);
            s.rollbackTransaction(tx);
            assertNotNull(k1, tag + ": kid-1 lost");
            assertNotNull(k2, tag + ": kid-2 lost");
            assertEquals("первый", k1.getName(), tag + ": kid-1 name");
            assertEquals("второй", k2.getName(), tag + ": kid-2 name");
        } finally {
            s.shutdown();
        }
    }

    @Test
    @DisplayName("S1: read-tx читает родителя, COMMIT → целостность")
    public void s1ParentOnlyReadCommit() throws Exception {
        final Path db = temp.resolve("s1");
        seed(db);
        final IXdFileStorage s = open(db, "s1");
        try {
            final IXdStorageTransaction tx = s.beginTransaction();
            final RcFam fam = s.load(RcFam.class, "fam-1", tx);
            assertNotNull(fam);
            s.commitTransaction(tx);   // ← the shape: the read-tx COMMIT
        } finally {
            s.shutdown();
        }
        assertIntact(db, "s1");
    }

    @Test
    @DisplayName("S2: read-tx читает родителя + ЛЕНИВЫХ детей, COMMIT → целостность")
    public void s2LazyChildrenReadCommit() throws Exception {
        final Path db = temp.resolve("s2");
        seed(db);
        final IXdFileStorage s = open(db, "s2");
        try {
            final IXdStorageTransaction tx = s.beginTransaction();
            final RcFam fam = s.load(RcFam.class, "fam-1", tx);
            assertNotNull(fam);
            // the LAZY walk: the AutoSave/LoadByGetMethod field fires the loads
            final List<RcKid> kids = fam.getKids();
            assertEquals(2, kids.size(), "the lazy kids loaded in the read-tx");
            assertEquals("первый", kids.get(0).getName());
            s.commitTransaction(tx);   // ← the shape: COMMIT after the lazy walk
        } finally {
            s.shutdown();
        }
        assertIntact(db, "s2");
    }

    @Test
    @DisplayName("S3: read-tx грузит детей напрямую по id, COMMIT → целостность")
    public void s3DirectChildrenReadCommit() throws Exception {
        final Path db = temp.resolve("s3");
        seed(db);
        final IXdFileStorage s = open(db, "s3");
        try {
            final IXdStorageTransaction tx = s.beginTransaction();
            assertNotNull(s.load(RcKid.class, "kid-1", tx));
            assertNotNull(s.load(RcKid.class, "kid-2", tx));
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }
        assertIntact(db, "s3");
    }

    @Test
    @DisplayName("S4: ЗАПИСЬ внутри read-tx (lazy-triggered getOrCreate-форма), COMMIT → целостность")
    public void s4WriteInsideReadTxCommit() throws Exception {
        final Path db = temp.resolve("s4");
        seed(db);
        final IXdFileStorage s = open(db, "s4");
        try {
            final IXdStorageTransaction tx = s.beginTransaction();
            final RcFam fam = s.load(RcFam.class, "fam-1", tx);
            assertNotNull(fam);
            // the FTS-v2-era shape: the lazy-triggered write inside the read tx
            // (the getOrCreate analog: a NEW kid lands under the read-tx)
            fam.getKids().add(new RcKid("kid-3", "третий"));
            s.update(fam);   // the change flow (the re-save = the first-committer-wins refusal)
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }
        // the integrity: the ORIGINAL kids intact + kid-3 present
        final IXdFileStorage s2 = open(db, "s4v");
        try {
            final IXdStorageTransaction tx = s2.beginTransaction();
            final RcFam fam = s2.load(RcFam.class, "fam-1", tx);
            assertNotNull(fam);
            assertEquals(3, fam.getKids().size(), "the fam kids = 3 after the write");
            final RcKid k1 = s2.load(RcKid.class, "kid-1", tx);
            final RcKid k2 = s2.load(RcKid.class, "kid-2", tx);
            final RcKid k3 = s2.load(RcKid.class, "kid-3", tx);
            s2.rollbackTransaction(tx);
            assertEquals("первый", k1.getName());
            assertEquals("второй", k2.getName());
            assertEquals("третий", k3.getName());
        } finally {
            s2.shutdown();
        }
    }

    @Test
    @DisplayName("S2-твин ROLLBACK: паритет контроля (должен быть целым)")
    public void s2RollbackTwin() throws Exception {
        final Path db = temp.resolve("s2r");
        seed(db);
        final IXdFileStorage s = open(db, "s2r");
        try {
            final IXdStorageTransaction tx = s.beginTransaction();
            final RcFam fam = s.load(RcFam.class, "fam-1", tx);
            assertNotNull(fam);
            assertEquals(2, fam.getKids().size());
            s.rollbackTransaction(tx);
        } finally {
            s.shutdown();
        }
        assertIntact(db, "s2r");
    }
}
