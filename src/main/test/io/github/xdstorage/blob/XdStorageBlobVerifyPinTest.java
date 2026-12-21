package io.github.xdstorage.blob;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageVerifyReport;
import io.github.xdstorage.annotations.XdStorageBlob;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 82 BLOB: the verify layer pin. The clean base verifies OK with the blobs in
 * place; the corrupted content, the missing file and the orphan answer with
 * their findings; the sweep removes the orphan and the folder verifies OK again.
 */
@DisplayName("82 BLOB verify: the clean OK, the corrupt/missing/orphan findings, the sweep heals")
public class XdStorageBlobVerifyPinTest {

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class ScanCard {
        @XdStorageObjectId
        private Long id;
        @XdStorageBlob
        private byte[] scan;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public byte[] getScan() { return scan; }
        public void setScan(byte[] scan) { this.scan = scan; }
    }

    private static String seed(final Path folder, final String name) throws Exception {
        final byte[] data = "verify scan probe".getBytes(StandardCharsets.UTF_8);
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                name, folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final ScanCard card = new ScanCard();
            card.setScan(data);
            s.save(card, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }
        return new XdStorageBlobStore(folder).hashOf(data);
    }

    @Test
    @DisplayName("the clean base verifies OK; the damage answers with the findings; the sweep heals")
    public void verifyLayer() throws Exception {
        final Path folder = temp.resolve("scan");
        final String hash = seed(folder, "scan");

        // THE CLEAN: no blob findings on the intact folder
        XdStorageVerifyReport report = XdStorageProvider.verify(folder);
        assertTrue(report.findings.stream().noneMatch(f -> f.startsWith("BLOB")),
                "the intact blobs answer no findings, got: " + report.findings);

        // THE ORPHAN: an unreferenced blob file = the sweep candidate (a warning)
        final Path orphanDir = folder.resolve("blobs").resolve("ff");
        Files.createDirectories(orphanDir);
        final char[] f62 = new char[62];
        java.util.Arrays.fill(f62, 'f');
        Files.write(orphanDir.resolve(new String(f62)), "orphan content".getBytes(StandardCharsets.UTF_8));
        report = XdStorageProvider.verify(folder);
        assertTrue(report.findings.stream().anyMatch(f -> f.startsWith("BLOB ORPHAN")),
                "the unreferenced blob = the ORPHAN finding");
        // THE SWEEP: removes exactly the orphan, the referenced blob stays
        assertEquals(1, XdStorageProvider.sweepBlobs(folder.toString()),
                "the sweep deletes exactly the orphan");
        assertTrue(Files.exists(folder.resolve("blobs").resolve(hash.substring(0, 2))
                .resolve(hash.substring(2))), "the referenced blob survives the sweep");
        report = XdStorageProvider.verify(folder);
        assertTrue(report.findings.stream().noneMatch(f -> f.startsWith("BLOB")),
                "the swept folder verifies clean again");

        // THE MISSING: the referenced blob deleted = the corruption finding
        Files.delete(folder.resolve("blobs").resolve(hash.substring(0, 2)).resolve(hash.substring(2)));
        report = XdStorageProvider.verify(folder);
        assertTrue(report.findings.stream().anyMatch(f -> f.startsWith("BLOB MISSING")),
                "the absent referenced blob = the MISSING finding");

        // THE CORRUPT: the content that does not hash to its name
        final Path blobDir = folder.resolve("blobs").resolve(hash.substring(0, 2));
        Files.createDirectories(blobDir);
        Files.write(blobDir.resolve(hash.substring(2)), "tampered".getBytes(StandardCharsets.UTF_8));
        report = XdStorageProvider.verify(folder);
        assertTrue(report.findings.stream().anyMatch(f -> f.startsWith("BLOB CORRUPT")),
                "the content-hash mismatch = the CORRUPT finding");
    }
}
