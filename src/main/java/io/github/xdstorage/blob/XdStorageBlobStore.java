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

    /**
     * Opens the blob store over one base folder. The store is a thin view over
     * {@code <baseFolder>/blobs/} — no locks, no state: every method touches the
     * files directly, so instances are cheap to create and safe to share.
     *
     * @param baseFolder the storage base folder (the same one MODEL.yaml lives in)
     */
    public XdStorageBlobStore(final Path baseFolder) {
        this.root = baseFolder.resolve("blobs");
    }

    /**
     * Creates the store from the folder spelling the services locator carries
     * (the convenience form the write/read hooks use — the spelling passes
     * through {@link java.nio.file.Paths#get} unchanged).
     *
     * @param folder the storage folder as spelled at open (absolute or relative)
     * @return the store over {@code <folder>/blobs/}
     */
    public static XdStorageBlobStore forFolder(final String folder) {
        return new XdStorageBlobStore(java.nio.file.Paths.get(folder));
    }

    /**
     * Computes the SHA-256 hex of the bytes — the content address every record
     * field carries instead of the payload. The verify layer uses this to
     * re-derive the references from the materialised fields: a loaded record
     * holds the bytes (the eager mode), while its YAML on disk holds only this
     * hash.
     *
     * @param data the payload to hash; may be empty, never null-checked here —
     *             the callers pass the live field values
     * @return the 64-character lowercase hex digest
     */
    public String hashOf(final byte[] data) {
        return hash(data);
    }

    /**
     * Writes the bytes into the content-addressed file and returns their
     * SHA-256 hex — the value the record field persists. The write is the
     * dedup no-op when the file already exists (the same content = the same
     * address), and the 10 MB cap refuses the payloads beyond the attachment
     * class before any disk touch.
     *
     * @param data the payload to persist; the size cap 10 MB applies
     * @return the 64-character lowercase hex digest — what the record YAML stores
     * @throws IllegalArgumentException when the payload exceeds the 10 MB cap
     * @throws IOException              when the directories or the file cannot be written
     */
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

    /**
     * Reads the payload back by its content address — the load path of every
     * {@code @XdStorageBlob} field: the record YAML carried the hash, this call
     * returns the bytes the hash committed to. The read is all-or-nothing: a
     * missing or partially written file surfaces as an exception, never as a
     * silently truncated array.
     *
     * @param hash the 64-character hex the record field carries
     * @return the exact bytes the {@link #write} acknowledged
     * @throws IOException when the blob file is missing or unreadable — the
     *                     callers degrade to the null field + the warning per
     *                     the tolerant-reader contract
     */
    public byte[] read(final String hash) throws IOException {
        return Files.readAllBytes(pathFor(hash));
    }

    /**
     * Verifies one blob's integrity: the file exists and its content still
     * hashes to the address it lives under. The folder-level audit walks every
     * blob this way (the XdStorageFolderVerifier blob layer).
     *
     * @param hash the content address to check
     * @return {@code true} when the file exists and the content matches the
     *         address; {@code false} on either the absence or the mismatch
     * @throws IOException when the file cannot be read
     */
    public boolean verify(final String hash) throws IOException {
        final Path file = pathFor(hash);
        if (!Files.exists(file)) {
            return false;
        }
        final byte[] data = Files.readAllBytes(file);
        return hash(data).equals(hash);
    }

    /**
     * Removes the blobs no record references — the orphan sweep after the
     * deletes. The referenced set comes from the caller (the text-level scan
     * of the record YAMLs): this method only diffs and deletes, so the sweep
     * is safe to run repeatedly. The rollbacks leave such orphans by design
     * (the write-ahead order protects the commit path), and this is their
     * cleaner.
     *
     * @param referencedHashes the hashes the live records still carry
     * @return the deleted file count
     * @throws IOException when the blobs tree cannot be walked or a file deleted
     */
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
