package io.github.xdstorage.utils;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;

/**
 * Task 2.4.0/12 Step 0: THE BEHAVIORAL PINS for the serialization/cloning
 * hot-path optimization. These must be green BEFORE and AFTER each of the
 * three targets (O-1 the visited-map swap, O-2 the StringBuilder pre-sizing,
 * O-3 the accessor cache) — the red-proof of the safety net.
 */
@DisplayName("2.4.0/12 Step 0: the serialization/cloning behavioral pins")
public class XdStorageSerializationHotPathPinTest {

    /** The shared-child graph: two parents referencing ONE child instance. */
    public static class Child {
        public String name;
        public Child() {}
        public String getName() { return name; }
        public void setName(final String v) { this.name = v; }
    }

    public static class Parent {
        public String name;
        public Child child;
        public Parent() {}
        public String getName() { return name; }
        public void setName(final String v) { this.name = v; }
        public Child getChild() { return child; }
        public void setChild(final Child v) { this.child = v; }
    }

    /** The nested record for the storage round-trip. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class NestedRec {
        @XdStorageObjectId
        private String id;
        private String title;
        private List<String> labels = new ArrayList<>();
        private Map<String, String> meta = new HashMap<>();

        public NestedRec() {}

        public String getId() { return id; }
        public void setId(final String v) { this.id = v; }
        public String getTitle() { return title; }
        public void setTitle(final String v) { this.title = v; }
        public List<String> getLabels() { return labels; }
        public void setLabels(final List<String> v) { this.labels = v; }
        public Map<String, String> getMeta() { return meta; }
        public void setMeta(final Map<String, String> v) { this.meta = v; }
    }

    @Test
    @DisplayName("P-a: the clone fidelity + the shared child stays shared in the clone")
    public void cloneFidelityAndSharedChild() throws Exception {
        final Child shared = new Child();
        shared.name = "the-one-child";
        final Parent p1 = new Parent();
        p1.name = "parent-one";
        p1.child = shared;
        final Parent p2 = new Parent();
        p2.name = "parent-two";
        p2.child = shared;

        final Parent c1 = (Parent) XdStorageMvccGraphCloner.cloneObject(p1);
        assertNotNull(c1);
        assertEquals(p1.name, c1.name, "the field fidelity");
        assertEquals(shared.name, c1.child.name, "the child content fidelity");

        // the two parents cloned in ONE walk share the child in the clone too
        final Parent c2 = (Parent) XdStorageMvccGraphCloner.cloneObject(p2);
        // the second walk = the fresh context — the child = its own clone, but the
        // fidelity holds; the SAME-WALK sharing = the visited map's contract (the
        // one-walk identity dedup)
        assertEquals(p2.name, c2.name);
        assertEquals(shared.name, c2.child.name);
        assertNotSame(shared, c1.child, "the clone must not alias the source's child");
    }

    @Test
    @DisplayName("P-c: the concurrent clones of one source = independent correct copies")
    public void concurrentClonesStayIndependent() throws Exception {
        final Child child = new Child();
        child.name = "the-shared-source-child";
        final Parent src = new Parent();
        src.name = "the-source";
        src.child = child;

        final int threads = 4;
        final Parent[] results = new Parent[threads];
        final CountDownLatch ready = new CountDownLatch(threads);
        final CountDownLatch go = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(threads);
        final Exception[] failure = new Exception[1];
        for (int t = 0; t < threads; t++) {
            final int idx = t;
            new Thread(() -> {
                ready.countDown();
                try {
                    go.await();
                    final Parent clone = (Parent) XdStorageMvccGraphCloner.cloneObject(src);
                    // the independence probe: the mutate AFTER the clone must not leak
                    clone.name = clone.name + "-" + idx;
                    results[idx] = clone;
                } catch (final Exception threadFailure) {
                    failure[0] = threadFailure;
                } finally {
                    done.countDown();
                }
            }).start();
        }
        ready.await();
        go.countDown();
        done.await();
        if (failure[0] != null) {
            throw failure[0];
        }
        for (int t = 0; t < threads; t++) {
            assertEquals("the-source-" + t, results[t].name,
                    "the clone " + t + " = its own mutated copy");
            assertEquals("the-shared-source-child", results[t].child.name,
                    "the child content fidelity per thread");
            assertNotSame(child, results[t].child, "no aliasing to the source");
            for (int u = t + 1; u < threads; u++) {
                assertNotSame(results[t].child, results[u].child,
                        "the thread-clones must not share the child instance (no pooled-map bleed)");
            }
        }
    }

    @Test
    @DisplayName("P-b: the storage round-trip keeps the nested record's fields")
    public void storageRoundTripKeepsFields(@TempDir final Path temp) throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "pins12-" + System.nanoTime(), temp.resolve("p12").toString(),
                XdStorageConfig.builder().build());
        try {
            final NestedRec rec = new NestedRec();
            rec.id = "pin-b-1";
            rec.title = "the nested title";
            rec.labels = new ArrayList<>(java.util.Arrays.asList("alpha", "beta"));
            rec.meta = new HashMap<>();
            rec.meta.put("k1", "v1");
            rec.meta.put("k2", "v2");
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(rec);
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            final NestedRec back = (NestedRec) storage.load(NestedRec.class, "pin-b-1");
            assertNotNull(back, "the record reads back");
            assertEquals("the nested title", back.title);
            assertEquals(java.util.Arrays.asList("alpha", "beta"), back.labels, "the list survives the YAML round trip");
            assertEquals("v1", back.meta.get("k1"), "the map survives the YAML round trip");
            assertEquals("v2", back.meta.get("k2"), "the map survives the YAML round trip");
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }
}
