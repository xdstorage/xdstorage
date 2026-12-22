package io.github.xdstorage.vector;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStorageVectorHit;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageVector;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 86 VECTOR: the semantic search pin — the kNN order on the crafted 2-D
 * vectors, the dimension guard, the round-trip, the blob dedup, the reopen.
 */
@DisplayName("86 VECTOR: the exact cosine kNN, the guard, the round-trip, the dedup")
public class XdStorageVectorSearchPinTest {

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class VecDoc {
        @XdStorageObjectId
        private Long id;
        private String title;
        @XdStorageVector(dimensions = 2)
        private byte[] embedding;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public byte[] getEmbedding() { return embedding; }
        public void setEmbedding(byte[] embedding) { this.embedding = embedding; }
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class PlainDoc {
        @XdStorageObjectId
        private Long id;
        private String title;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
    }

    @Test
    @DisplayName("the kNN order, the guard, the round-trip, the dedup, the reopen")
    public void vectorRound() throws Exception {
        final Path folder = temp.resolve("vec");
        final float[] east = {1.0f, 0.0f};
        final float[] north = {0.0f, 1.0f};
        final float[] northeast = {0.7071f, 0.7071f};
        final float[] farEast = {0.996f, 0.087f};   // ~5° off east

        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "vec-1", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            for (final float[] v : new float[][]{east, north, northeast, farEast, east}) {
                // the east vector TWICE — the identical content = the dedup proof
                final VecDoc d = new VecDoc();
                d.setTitle("vec-" + (int) (v[0] * 1000) + "-" + (int) (v[1] * 1000)
                        + "-" + System.nanoTime() % 100000);
                d.setEmbedding(XdStorageVectorSearchManager.floatsToBytes(v));
                s.save(d, tx);
            }
            s.commitTransaction(tx);

            // THE ROUND-TRIP: the materialised bytes = the identical floats
            final IXdStorageTransaction rtx = s.beginTransaction(60_000L);
            final VecDoc first = s.load(VecDoc.class, c -> true, rtx).iterator().next();
            assertArrayEquals(east, XdStorageVectorSearchManager.toFloats(first.getEmbedding(), 2),
                    "the vector round-trips byte-exact");
            rtx.rollback();

            // THE kNN: the query = east → both east copies answer ~1.0 first (the
            // two east-family docs), then the farEast (~5°), the northeast (~45°),
            // the north LAST (the orthogonal = 0)
            final List<XdStorageVectorHit> hits = s.findNearest(VecDoc.class, east, 5, s.beginTransaction(60_000L));
            assertEquals(5, hits.size(), "all five answer");
            assertTrue(hits.get(0).getScore() > 0.999 && hits.get(1).getScore() > 0.999,
                    "the identical vectors answer ~1.0 at the top");
            for (int i = 1; i < hits.size(); i++) {
                assertTrue(hits.get(i - 1).getScore() >= hits.get(i).getScore(),
                        "the cosine order desc");
            }
            assertTrue(hits.get(4).getScore() < 0.1,
                    "the orthogonal vector answers last with ~0: " + hits.get(4).getScore());
        } finally {
            s.shutdown();
        }

        // THE REOPEN: the index + the search live cold
        final IXdFileStorage cold = XdStorageProvider.newOrGetFileStorage(
                "vec-cold", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = cold.beginTransaction(60_000L);
            final List<XdStorageVectorHit> hits = cold.findNearest(VecDoc.class, east, 2, tx);
            assertEquals(2, hits.size(), "the cold kNN answers k");
            assertTrue(hits.get(0).getScore() > 0.999, "the cold top hit = the identical vector");
            tx.rollback();

            // THE DIMENSION GUARD: the 3-D query = the named refusal
            final IXdStorageTransaction gtx = cold.beginTransaction(60_000L);
            try {
                cold.findNearest(VecDoc.class, new float[]{1, 2, 3}, 2, gtx);
                throw new AssertionError("the dimension guard must refuse");
            } catch (final io.github.xdstorage.exceptions.XdStorageException named) {
                assertTrue(named.getMessage().contains("dimensions"),
                        "the refusal names the dimensions: " + named.getMessage());
            }
            gtx.rollback();

            // THE NO-VECTOR CLASS: the honest empty
            final IXdStorageTransaction ptx = cold.beginTransaction(60_000L);
            final PlainDoc plain = new PlainDoc();
            plain.setTitle("no vectors here");
            cold.save(plain, ptx);
            cold.commitTransaction(ptx);
            final IXdStorageTransaction qtx = cold.beginTransaction(60_000L);
            assertTrue(cold.findNearest(PlainDoc.class, east, 2, qtx).isEmpty(),
                    "the vector-less class answers the honest empty");
            qtx.rollback();
        } finally {
            cold.shutdown();
        }

        // THE BLOB DEDUP: the identical vectors = one blob file
        final Path vecFolder = folder.resolve("blobs");
        final long vectorBlobs = Files.walk(vecFolder).filter(Files::isRegularFile)
                .filter(p -> p.toFile().length() == 8)   // the 2-dim × 4 bytes = 8
                .count();
        assertEquals(4, vectorBlobs,
                "the five vectors, two identical → four unique blobs: " + vectorBlobs);
    }
}
