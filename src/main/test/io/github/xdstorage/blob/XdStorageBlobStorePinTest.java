package io.github.xdstorage.blob;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 82 BLOB: the blob store pin — the content-addressed round-trip, the dedup,
 * the integrity, the orphan sweep.
 */
@DisplayName("82 BLOB store: content-addressed round-trip, dedup, integrity, sweep")
public class XdStorageBlobStorePinTest {

    @TempDir
    Path temp;

    private static Path blobFile(Path root, String hash) {
        return root.resolve("blobs").resolve(hash.substring(0, 2)).resolve(hash.substring(2));
    }

    @Test
    @DisplayName("round-trip: bytes in → hash → identical bytes out")
    public void roundTrip() throws Exception {
        final io.github.xdstorage.blob.XdStorageBlobStore store = new XdStorageBlobStore(temp);
        final byte[] data = "руны Старшего Футарка — 24 знака сакрального знания".getBytes("UTF-8");
        final String hash = store.write(data);
        assertEquals(64, hash.length(), "the SHA-256 hex = 64 chars");
        assertTrue(store.verify(hash), "the integrity check passes");
        assertArrayEquals(data, store.read(hash), "the round-trip is byte-exact");
    }

    @Test
    @DisplayName("dedup: the same content written twice = one file")
    public void dedup() throws Exception {
        final io.github.xdstorage.blob.XdStorageBlobStore store = new XdStorageBlobStore(temp);
        final byte[] data = "dedup probe".getBytes("UTF-8");
        store.write(data);
        final String hash2 = store.write(data);
        final long files = Files.walk(temp.resolve("blobs"))
                .filter(Files::isRegularFile).count();
        assertEquals(1, files, "exactly one blob file for the duplicate content");
    }

    @Test
    @DisplayName("integrity: the corrupted blob fails verify; the orphan sweep deletes")
    public void integrityAndSweep() throws Exception {
        final io.github.xdstorage.blob.XdStorageBlobStore store = new XdStorageBlobStore(temp);
        final byte[] data = "sweep integrity probe".getBytes("UTF-8");
        final String hash = store.write(data);
        assertTrue(store.verify(hash), "the integrity passes on the fresh blob");
        // corrupt the blob file
        Files.write(blobFile(temp, hash), "corrupted!".getBytes("UTF-8"));
        assertFalse(store.verify(hash), "the corrupted blob fails the verify");
        // the sweep: the referenced set = empty → the blob = orphan → deleted
        assertEquals(1, store.sweep(java.util.Collections.emptySet()), "the orphan sweep removes the unreferenced");
        assertFalse(Files.exists(blobFile(temp, hash)), "the orphan file gone");
    }
}
