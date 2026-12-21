package io.github.xdstorage.blob;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 82 BLOB: the engine integration pin. The save routes the annotated byte[] into
 * the content-addressed side file and the record YAML carries the SHA-256 hash;
 * the load materialises the bytes back. The dedup = one file for the duplicate
 * content; the oversized blob refuses the save.
 */
@DisplayName("82 BLOB integration: hash in YAML, byte-exact round-trip, dedup, 10MB refusal")
public class XdStorageBlobIntegrationPinTest {

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class RuneCard {
        @XdStorageObjectId
        private Long id;
        @XdStorageFullTextSearchField
        private String title;
        @XdStorageBlob(mimeType = "image/png")
        private byte[] image;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public byte[] getImage() { return image; }
        public void setImage(byte[] image) { this.image = image; }
    }

    /** The bytes with a binary head — the record file must never carry their text form. */
    private static byte[] pngBytes() {
        final byte[] payload = "руны Старшего Футарка".getBytes(StandardCharsets.UTF_8);
        final byte[] out = new byte[payload.length + 4];
        out[0] = (byte) 0x89;
        out[1] = 'P';
        out[2] = 'N';
        out[3] = 'G';
        System.arraycopy(payload, 0, out, 4, payload.length);
        return out;
    }

    @Test
    @DisplayName("round-trip: the YAML carries the hash, the reopen restores the exact bytes")
    public void roundTripViaYamlHash() throws Exception {
        final Path folder = temp.resolve("blob-rt");
        final byte[] image = pngBytes();
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "blob-rt", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final RuneCard card = new RuneCard();
            card.setTitle("Футарк");
            card.setImage(image);
            s.save(card, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }

        final XdStorageBlobStore probe = new XdStorageBlobStore(folder);
        final String hash = probe.hashOf(image);
        final Path blobFile = folder.resolve("blobs")
                .resolve(hash.substring(0, 2)).resolve(hash.substring(2));
        assertTrue(Files.exists(blobFile), "the content-addressed blob file exists");

        // THE RECORD SHAPE: exactly one record file holds the hash; it knows the
        // byte[] type and never carries the bytes' text form
        try (Stream<Path> walk = Files.walk(folder)) {
            final java.util.List<Path> records = walk.filter(Files::isRegularFile)
                    .filter(p -> !p.startsWith(folder.resolve("blobs")))
                    .filter(p -> {
                        try {
                            return new String(Files.readAllBytes(p), StandardCharsets.UTF_8).contains(hash);
                        } catch (final java.io.IOException e) {
                            return false;
                        }
                    })
                    .collect(java.util.stream.Collectors.toList());
            assertEquals(1, records.size(), "exactly one record file references the hash");
            final String yaml = new String(Files.readAllBytes(records.get(0)), StandardCharsets.UTF_8);
            assertTrue(yaml.contains("[B"), "the field type is the byte[] ('[B')");
            assertTrue(!yaml.contains("Старшего Футарка"),
                    "the record file never carries the blob payload");
            assertTrue(Files.size(records.get(0)) < 2000,
                    "the record stays small — a hash, not a byte wall");
        }

        // THE COLD ROUND-TRIP: the reopen materialises the bytes from the blob file
        final IXdFileStorage cold = XdStorageProvider.newOrGetFileStorage(
                "blob-rt-cold", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction qtx = cold.beginTransaction(60_000L);
            final java.util.Collection<?> hits =
                    cold.find(RuneCard.class, null, "Футарк", 10, false, qtx);
            assertEquals(1, hits.size(), "the card is found");
            final RuneCard restored = (RuneCard)
                    ((io.github.xdstorage.fts.XdStorageStringTermsHit) hits.iterator().next()).getObject();
            assertArrayEquals(image, restored.getImage(), "the bytes round-trip byte-exact");
            qtx.rollback();
        } finally {
            cold.shutdown();
        }
    }

    @Test
    @DisplayName("dedup: two records with the same bytes = one blob file")
    public void dedupAcrossRecords() throws Exception {
        final Path folder = temp.resolve("blob-dedup");
        final byte[] image = pngBytes();
        final XdStorageBlobStore store = new XdStorageBlobStore(folder);
        assertEquals(store.hashOf(image), store.hashOf(image.clone()),
                "the hash is content-addressed (the clone hashes identically)");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "blob-dedup", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            for (int i = 0; i < 2; i++) {
                final RuneCard card = new RuneCard();
                card.setTitle("карта " + i);
                card.setImage(image);
                s.save(card, tx);
            }
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }
        try (Stream<Path> walk = Files.walk(folder.resolve("blobs"))) {
            assertEquals(1, walk.filter(Files::isRegularFile).count(),
                    "the duplicate content = exactly one blob file");
        }
    }

    @Test
    @DisplayName("the oversized blob refuses the save")
    public void oversizedRefusal() {
        final Path folder = temp.resolve("blob-big");
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "blob-big", folder.toString(), 128, FilesFormat.YAML);
        try {
            final byte[] tooBig = new byte[10 * 1024 * 1024 + 1];
            assertThrows(Exception.class, () -> {
                final IXdStorageTransaction tx = s.beginTransaction(60_000L);
                final RuneCard card = new RuneCard();
                card.setTitle("too big");
                card.setImage(tooBig);
                s.save(card, tx);
                s.commitTransaction(tx);
            }, "the 10MB+1 blob refuses the save");
        } finally {
            s.shutdown();
        }
    }
}
