package io.github.xdstorage.blob;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Set;

/**
 * 82 BLOB: the content-addressed blob file store.
 *
 * <p>The blobs live in {@code <base>/blobs/<prefix>/<hash>} where the prefix =
 * the first 2 hex chars of the SHA-256 (the directory fan-out). The dedup =
 * free: the same content = the same hash = one file (the write is a no-op if
 * the file exists).</p>
 *
 * <p>The integrity: the hash = the checksum; {@link #verify(String)} checks
 * the file content against the hash. {@link #sweep(Set)} removes the blobs
 * not referenced by any record (the orphan cleanup after the deletes).</p>
 *
 * <p>The stateless design: all methods take the store root path. The engine
 * instantiates one per open, passes it to the field processing.</p>
 */
public final class XdStorageBlobStore {

    private static final int PREFIX_LEN = 2;
    private static final String ALGORITHM = "SHA-256";
    private static final String HEX = "0123456789abcdef";
    private static final int MAX_BLOB_SIZE = 10 * 1024 * 1024;

    private final Path root;

    public XdStorageBlobStore(final Path baseFolder) {
        this.root = baseFolder.resolve("blobs");
    }

    /** The factory from the storage-folder spelling the services locator carries. */
    public static XdStorageBlobStore forFolder(final String folder) {
        return new XdStorageBlobStore(java.nio.file.Paths.get(folder));
    }

    /** The content hash of the bytes — the verify sweep re-derives the references
     *  from the materialised fields (the record YAML holds the hash only before load). */
    public String hashOf(final byte[] data) {
        return hash(data);
    }

    /** Writes the bytes to the content-addressed file. Returns the SHA-256 hex.
     *  The existing file with the same hash = the no-op (the dedup). */
    public String write(final byte[] data) throws IOException {
        if (data != null && data.length > MAX_BLOB_SIZE) {
            throw new IllegalArgumentException("82 BLOB: the blob size " + data.length
                    + " bytes exceeds the 10 MB limit — use the file system for larger files");
        }
        final String hash = hash(data);
        final Path file = pathFor(hash);
        if (!Files.exists(file)) {
            Files.createDirectories(file.getParent());
            Files.write(file, data);
        }
        return hash;
    }

    /** Reads the blob bytes. Throws if the file is missing. */
    public byte[] read(final String hash) throws IOException {
        return Files.readAllBytes(pathFor(hash));
    }

    /** Checks the file exists and the content hash matches. */
    public boolean verify(final String hash) throws IOException {
        final Path file = pathFor(hash);
        if (!Files.exists(file)) {
            return false;
        }
        final byte[] data = Files.readAllBytes(file);
        return hash(data).equals(hash);
    }

    /** 83 AUDIT2-style sweep: removes the blobs not referenced by any record.
     *  Returns the deleted file count. */
    public int sweep(final Set<String> referencedHashes) throws IOException {
        if (!Files.isDirectory(root)) {
            return 0;
        }
        int deleted = 0;
        try (DirectoryStream<Path> dirs = Files.newDirectoryStream(root)) {
            for (final Path dir : dirs) {
                if (!Files.isDirectory(dir)) continue;
                try (DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
                    for (final Path file : files) {
                        final String hash = dir.getFileName().toString() + file.getFileName();
                        if (!referencedHashes.contains(hash)) {
                            Files.deleteIfExists(file);
                            deleted++;
                        }
                    }
                }
            }
        }
        return deleted;
    }

    private Path pathFor(final String hash) {
        return root.resolve(hash.substring(0, PREFIX_LEN)).resolve(hash.substring(PREFIX_LEN));
    }

    private static String hash(final byte[] data) {
        try {
            final MessageDigest md = MessageDigest.getInstance(ALGORITHM);
            final byte[] digest = md.digest(data);
            final StringBuilder sb = new StringBuilder(digest.length * 2);
            for (final byte b : digest) {
                sb.append(HEX.charAt((b >> 4) & 0xF)).append(HEX.charAt(b & 0xF));
            }
            return sb.toString();
        } catch (final NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 not available", impossible);
        }
    }
}
