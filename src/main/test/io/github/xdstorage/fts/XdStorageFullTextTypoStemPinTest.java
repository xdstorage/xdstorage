package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Collection;

import static org.junit.jupiter.api.Assertions.*;

/** 67 FTYSPOSTEM: the long-RU-word typo must find through the automatic Damerau
 *  scan (phase-2), end to end on a COLD reopen. */
@DisplayName("67: the long-RU typo finds through the automatic Damerau scan")
public class XdStorageFullTextTypoStemPinTest {

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class TypoNote {
        @XdStorageObjectId
        private Long id;
        @XdStorageFullTextSearchField
        private String title;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
    }

    @Test
    public void longRuTypoFindsEndToEnd() throws Exception {
        final Path folder = temp.resolve("typo");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "typo-pin", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final TypoNote good = new TypoNote();
            good.setTitle("восстановление после сбоя");
            s.save(good, tx);
            final TypoNote other = new TypoNote();
            other.setTitle("совсем другой документ");
            s.save(other, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }
        // THE COLD REOPEN (the wrappers re-derived, the catalogue re-read)
        final IXdFileStorage cold = XdStorageProvider.newOrGetFileStorage(
                "typo-pin-cold", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = cold.beginTransaction(60_000L);
            final Collection<?> exact = cold.find(TypoNote.class, null, "восстановление", 50, false, tx);
            assertEquals(1, exact.size(), "the exact word finds: " + exact.size());
            final Collection<?> typo = cold.find(TypoNote.class, null, "восстоновление", 50, false, tx);
            assertEquals(1, typo.size(), "THE TYPO FINDS through the automatic Damerau scan");
            tx.commit();
        } finally {
            cold.shutdown();
        }
    }

    /** The second class whose title CARRIES the typo itself — its exact root sits in
     *  the same tier as the first class's typo query (the lottery regression). */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class TypoTask {
        @XdStorageObjectId
        private Long id;
        @XdStorageFullTextSearchField
        private String title;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
    }

    @Test
    @DisplayName("67: two classes in the tier — the filtered search finds ITS doc deterministically")
    public void typoUnionNotHashLottery() throws Exception {
        final Path folder = temp.resolve("lottery");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "lottery-pin", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final TypoNote note = new TypoNote();
            note.setTitle("восстановление после сбоя");
            s.save(note, tx);
            final TypoTask task = new TypoTask();
            task.setTitle("восстоновление моя опечатка");
            s.save(task, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }
        final IXdFileStorage cold = XdStorageProvider.newOrGetFileStorage(
                "lottery-pin-cold", folder.toString(), 128, FilesFormat.YAML);
        try {
            // NOTE: the cold reopen = the same JVM — the second open is the SEAT
            // conflict, so this leg re-opens through a fresh provider name only.
            final IXdStorageTransaction tx = cold.beginTransaction(60_000L);
            // the DocumentEntry-shaped filter: the typo query matches BOTH roots
            // (восстоновлен exact from the task + восстановлен by the Damerau from
            // the note) — the class filter must keep the note REGARDLESS of the
            // hash order the scan iterates the roots in.
            final Collection<?> hits = cold.find(TypoNote.class, null,
                    "восстоновление", 50, false, tx);
            assertEquals(1, hits.size(),
                    "the class-filtered typo search = the union, not the hash lottery: " + hits.size());
            // the cross-class collision: the note and the task both carry id=1 — the
            // collector keys by (class#id), so both hits exist and the filter keeps
            // the note's
            final Collection<?> taskHits = cold.find(TypoTask.class, null,
                    "восстоновление", 50, false, tx);
            assertEquals(1, taskHits.size(), "the task's own exact hit survives the collision fix");
            tx.commit();
        } finally {
            cold.shutdown();
        }
    }

    @Test
    public void probe() {
        final io.github.xdstorage.fts.index.XdStorageFullTextAnalyzer a =
                io.github.xdstorage.fts.index.XdStorageFullTextAnalyzer.getInstance();
        System.out.println("stem(good) = " + a.analyze("восстановление"));
        System.out.println("stem(typo) = " + a.analyze("восстоновление"));
        System.out.println("dist = " + io.github.xdstorage.fts.index.XdStorageFullTextAnalyzer
                .damerauLevenshtein("восстановлен", "восстоновлен"));
    }
}
