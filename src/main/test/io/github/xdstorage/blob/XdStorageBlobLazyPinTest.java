package io.github.xdstorage.blob;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageBlob;
import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 82 BLOB (the lazy mode, the owner's choice B): the lazy field loads null,
 * the explicit materializeBlobs fills the bytes; the eager fields load filled;
 * the second materialize is a no-op.
 */
@DisplayName("82 BLOB lazy: the null on load, the explicit fill, the eager control")
public class XdStorageBlobLazyPinTest {

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class MixedCard {
        @XdStorageObjectId
        private Long id;
        @XdStorageFullTextSearchField
        private String title;
        @XdStorageBlob(lazy = true)
        private byte[] lazyScan;
        @XdStorageBlob(lazy = false)
        private byte[] eagerScan;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(String t) { this.title = t; }
        public byte[] getLazyScan() { return lazyScan; }
        public void setLazyScan(byte[] b) { this.lazyScan = b; }
        public byte[] getEagerScan() { return eagerScan; }
        public void setEagerScan(byte[] b) { this.eagerScan = b; }
    }

    @Test
    @DisplayName("the lazy field loads null and fills explicitly; the eager field loads filled")
    public void lazyVsEager() throws Exception {
        final Path folder = temp.resolve("lazy");
        final byte[] lazyBytes = "ленивый скан руны".getBytes(StandardCharsets.UTF_8);
        final byte[] eagerBytes = "нетерпеливый скан руны".getBytes(StandardCharsets.UTF_8);
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "lazy", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final MixedCard card = new MixedCard();
            card.setTitle("карта");
            card.setLazyScan(lazyBytes);
            card.setEagerScan(eagerBytes);
            s.save(card, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }

        // THE COLD LOAD: the lazy field null, the eager field filled
        final IXdFileStorage cold = XdStorageProvider.newOrGetFileStorage(
                "lazy-cold", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = cold.beginTransaction(60_000L);
            final Collection<MixedCard> loaded = cold.load(MixedCard.class, c -> true, tx);
            assertEquals(1, loaded.size(), "the card loads");
            final MixedCard card = loaded.iterator().next();
            assertNull(card.getLazyScan(), "the lazy field loads null");
            assertArrayEquals(eagerBytes, card.getEagerScan(), "the eager field loads filled");

            // THE FILL: the explicit materialization
            assertEquals(1, XdStorageProvider.materializeBlobs(card),
                    "one lazy field materialized");
            assertArrayEquals(lazyBytes, card.getLazyScan(), "the lazy bytes fill byte-exact");

            // THE REPEAT: the registry entry survives the fills (any clone of the
            // record fills itself) — the repeat re-fills the same bytes
            assertEquals(1, XdStorageProvider.materializeBlobs(card),
                    "the materialization is repeatable (the entry survives for the clones)");
            assertArrayEquals(lazyBytes, card.getLazyScan(), "the repeat fills the same bytes");
            tx.rollback();
        } finally {
            cold.shutdown();
        }
    }
}
