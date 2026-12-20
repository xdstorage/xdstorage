package io.github.xdstorage.idgeneration;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 62 IDEXTREME: THE STALE-COUNTER REWIND SELF-HEAL. The shape (the live run,
 * the manual burn needed 4+ attempts): the base carries the counter record with
 * the counter BEHIND the actual occupied head (the explicit-id records written
 * above the counter's position) — the healthy Hi-Lo proposes the occupied ids,
 * the consecutive retry burns out, the save throws. THE FIX: at the exhausted
 * retry the save flips the generator into the occupied-probe scan branch — the
 * next generate() walks past the occupied ids and lands a free one.
 *
 * THE PIN CRAFTS THE EXACT SHAPE: the fresh base (the counter record created at
 * the FIRST auto save, counter=100) → the explicit ids 101..106 occupy the head
 * above the counter → close → reopen (the counter record = 100, the occupied =
 * 101..106) → the AUTO save: pre-fix = the throw after 5 consecutive collisions;
 * post-fix = the scan engages at the 5th, lands 107, and the subsequent autos
 * continue 108+ (the scan mode persists for the open lifetime — the same
 * behaviour the import-shape classes have).
 */
@DisplayName("62 IDEXTREME: the exhausted auto-id retry engages the scan — the stale rewind self-heals")
public class XdStorageIdExtremeRescanPinTest {

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class ExtremeNote {
        @XdStorageObjectId
        private Long id;
        private String title;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
    }

    @Test
    public void staleCounterRewindSelfHeals() throws Exception {
        final Path folder = temp.resolve("extreme");

        // 1/3: the fresh base — the FIRST AUTO save creates the counter record
        // (counter=100 after the first part) with id=1 landed
        final IXdFileStorage s1 = XdStorageProvider.newOrGetFileStorage(
                "extreme-1", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s1.beginTransaction(60_000L);
            final ExtremeNote seed = new ExtremeNote();
            seed.setTitle("the auto seed (creates the counter record)");
            s1.save(seed, tx);
            s1.commitTransaction(tx);
        } finally {
            s1.shutdown();
        }

        // 2/3: the reopen — the explicit ids 101..106 occupy the head ABOVE the
        // counter (100): the rewind shape
        final IXdFileStorage s2 = XdStorageProvider.newOrGetFileStorage(
                "extreme-2", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s2.beginTransaction(60_000L);
            for (int i = 101; i <= 106; i++) {
                final ExtremeNote occupied = new ExtremeNote();
                occupied.setId((long) i);
                occupied.setTitle("the explicit occupier " + i);
                s2.save(occupied, tx);
            }
            s2.commitTransaction(tx);
        } finally {
            s2.shutdown();
        }

        // 3/3: the reopen — the counter record = 100, the occupied = 101..106:
        // the AUTO save proposes 101..105 (the 5 collisions = the pre-fix throw),
        // the rescan engages, lands 107; the next autos continue 108+
        final IXdFileStorage s3 = XdStorageProvider.newOrGetFileStorage(
                "extreme-3", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s3.beginTransaction(60_000L);
            final ExtremeNote healed = new ExtremeNote();
            healed.setTitle("the auto save after the rewind");
            s3.save(healed, tx);
            final long healedId = healed.getId();
            assertTrue(healedId >= 107, "the auto id landed PAST the occupied head "
                    + "(101..106), got " + healedId);
            final ExtremeNote second = new ExtremeNote();
            second.setTitle("the next auto continues past");
            s3.save(second, tx);
            final long secondId = second.getId();
            assertTrue(secondId > healedId, "the subsequent auto continues forward: "
                    + secondId + " after " + healedId);
            s3.commitTransaction(tx);
            tx2Check(s3, healedId);
        } finally {
            s3.shutdown();
        }
    }

    private void tx2Check(final IXdFileStorage s, final long healedId) throws Exception {
        final IXdStorageTransaction tx = s.beginTransaction(60_000L);
        final ExtremeNote reloaded = s.load(ExtremeNote.class, healedId, tx);
        assertTrue(reloaded != null, "the healed record reloads by id");
        tx.commit();
    }
}
