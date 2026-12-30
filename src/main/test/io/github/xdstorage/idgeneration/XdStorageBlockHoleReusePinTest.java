package io.github.xdstorage.idgeneration;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE BLOCK-HOLE RECYCLING PIN (the collab task allocator-block-hole-reuse, the
 * live incident 2026-12-31): the Hi-Lo counter = the BLOCK water-mark — after the
 * ids 26-29 the counter sat at 100; the restart resumed at the NEXT block
 * (101-200) which sat ENTIRELY in the KB-era occupied region → every fresh write
 * collided → the KB-era shim exhausted → the writes 400'd while the holes 30-100
 * sat free. THE FIX: at the block jump the fresh block's head is probed —
 * occupied → the rewind to the head-scan (the probe skips the occupied and lands
 * in the holes of the passed blocks).
 *
 * THE PIN SHAPE: 30 docs seed the counter to 100 (the one-block bookkeeping);
 * the reopen fills 101-140 with the EXPLICIT ids (the import-shape — the block
 * 101-200 = occupied); the counter record is deleted (the recovery procedure);
 * the fresh open writes 3 docs — they must LAND in the holes (30-100), not the
 * exhaust. The bodies stay intact (the round-trip incident guard rides along).
 */
@DisplayName("the block-hole recycling: the writes land in the passed blocks' holes, not the exhaust")
public class XdStorageBlockHoleReusePinTest {

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class Doc {
        @XdStorageObjectId
        private Long id;
        @XdStorageFullTextSearchField
        private String body;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }
    }

    @Test
    @DisplayName("the counter=100 + the occupied 101-200: the fresh writes reuse the holes 30+")
    public void theHolesReuseAfterTheOccupiedBlock() throws Exception {
        final Path folder = temp.resolve("holes");
        // PHASE 1: 30 docs — the counter advances to the block boundary 100
        // (the one-block bookkeeping: the ids 1-30 materialized)
        IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "holes-1", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            for (int i = 0; i < 30; i++) {
                final Doc doc = new Doc();
                doc.setBody("the seed doc " + i);
                s.save(doc, tx);
            }
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }

        // PHASE 2: the import-shape occupation of the NEXT block: the explicit ids
        // 101-140 saved (the occupancy WITHOUT the bookkeeping — the KB-era shape)
        s = XdStorageProvider.newOrGetFileStorage(
                "holes-2", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            for (int i = 101; i <= 140; i++) {
                final Doc doc = new Doc();
                doc.setId((long) i);
                doc.setBody("the explicit doc " + i);
                s.save(doc, tx);
            }
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }

        // PHASE 2B: the KB-era occupation (the live incident's other half): the
        // explicit ids 2001-2050 saved — the shim's floor region also occupied
        s = XdStorageProvider.newOrGetFileStorage(
                "holes-2b", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            for (int i = 2001; i <= 2050; i++) {
                final Doc doc = new Doc();
                doc.setId((long) i);
                doc.setBody("the KB-era doc " + i);
                s.save(doc, tx);
            }
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }

        // PHASE 3: THE RECOVERY + THE FRESH WRITES: the counter record deleted
        // (the recovery procedure — the file-level op, the live shape), the fresh
        // open — the head-scan from 1 skips the occupied 1-30, 101-140, 2001-2050,
        // landing in the holes 31-100
        try {
            java.nio.file.Files.deleteIfExists(folder.resolve("structure")
                    .resolve("XdStorageLongIdCounterRecord.yaml"));
        } catch (final java.io.IOException deleteFailure) {
            throw new RuntimeException(deleteFailure);
        }
        s = XdStorageProvider.newOrGetFileStorage(
                "holes-3", folder.toString(), 128, FilesFormat.YAML,
                XdStorageConfig.builder().ftsEnabled(true).build());
        try {
            // the counter deletion = the file-level op; the restart = this fresh
            // open after the deletion (the file removed below via the folder walk —
            // here: emulate by the direct structure check)
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final Long[] landed = new Long[3];
            for (int i = 0; i < 3; i++) {
                final Doc doc = new Doc();
                doc.setBody("the post-recovery write " + i);
                s.save(doc, tx);
                landed[i] = doc.getId();
            }
            s.commitTransaction(tx);
            for (final Long id : landed) {
                assertTrue(id >= 31 && id <= 100,
                        "the fresh write landed in the holes (31-100), not the occupied"
                                + " block: got " + id);
            }
            // the bodies intact on the fresh reads
            final IXdStorageTransaction rtx = s.beginTransaction(60_000L);
            final Doc first = s.load(Doc.class, landed[0], rtx);
            assertTrue(first.getBody().contains("the post-recovery write"),
                    "the body intact: " + first.getBody());
            s.rollbackTransaction(rtx);
        } finally {
            s.shutdown();
        }
    }
}
