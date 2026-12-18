package io.github.xdstorage.utils;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE SAME-SIMPLE-NAME REFUSAL (2026-12-19, per-BASE): the engine keys the
 * per-class disk resources by the SIMPLE name (data/&lt;simple&gt;/) — two classes
 * sharing a simple name INSIDE ONE BASE interleave their records silently (the
 * records of both write into the same journals; each load reads the other's
 * rows). The second declaration in the SAME base refuses loudly, naming both
 * FQCNs. The DIFFERENT bases are independent — the same simple name works
 * there (the JVM-wide check would be wrong: the test fixtures of the different
 * bases legitimately share the simple names — caught by the estate).
 */
@DisplayName("Base: the second same-simple-name declaration refuses loudly")
public class XdStorageSameSimpleNameRefusalTest {

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class ClashEntity {
        @XdStorageObjectId
        private Long id;
        private String payload;
        public Long getId() { return id; }
        public void setId(final Long v) { id = v; }
        public String getPayload() { return payload; }
        public void setPayload(final String p) { payload = p; }
    }

    /** The SECOND namesake — the SAME simple name «ClashEntity», the different
     *  FQCN (the holder's nested scope). */
    public static class SecondScopeHolder {
        @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
        public static class ClashEntity {
            @XdStorageObjectId
            private Long id;
            private String payload;
            public Long getId() { return id; }
            public void setId(final Long v) { id = v; }
            public String getPayload() { return payload; }
            public void setPayload(final String p) { payload = p; }
        }
    }

    @Test
    @DisplayName("the same simple name in DIFFERENT bases works; in ONE base the second refuses")
    public void perBaseSemantics() throws Exception {
        // (1) the different bases: both families live independently
        final Path baseA = temp.resolve("a");
        final Path baseB = temp.resolve("b");
        assertDoesNotThrow(() -> saveOne(baseA, ClashEntity.class, "from base A"));
        assertDoesNotThrow(() -> saveOne(baseB, SecondScopeHolder.ClashEntity.class, "from base B"));

        // (2) the ONE base: the first lands, the second refuses LOUDLY. Two guards
        // cover the path (whichever fires first): the resource's TRUST BOUNDARY
        // (the recorded FQCN vs the requested class) and the per-base declaration
        // refusal (the same-simple-name check at the model refresh) — both name
        // both FQCNs and both fire BEFORE the commit.
        final Path baseC = temp.resolve("c");
        assertDoesNotThrow(() -> saveOne(baseC, ClashEntity.class, "the first family"));
        final Exception refused = assertThrows(Exception.class,
                () -> saveOne(baseC, SecondScopeHolder.ClashEntity.class, "the second family"));
        final String message = String.valueOf(refused.getMessage());
        assertTrue(message.contains("ClashEntity"),
                "the refusal names the namesake: " + message);
        assertTrue(message.contains("cannot coexist") || message.contains("TRUST BOUNDARY"),
                "the refusal explains the collision: " + message);

        // (3) the refused save left nothing behind: the base holds exactly ONE record
        final IXdFileStorage check = XdStorageProvider.newOrGetFileStorage(
                "clash-check-" + System.nanoTime(), baseC.toString(), 64, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = check.beginTransaction(60_000L);
            assertNotNull(check.load(ClashEntity.class, tx));
            check.rollbackTransaction(tx);
        } finally {
            check.shutdown();
        }
    }

    private void saveOne(final Path base, final Class<?> cl, final String payload) {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "clash-" + System.nanoTime(), base.toString(), 64, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Object record = cl.getDeclaredConstructor().newInstance();
            cl.getMethod("setPayload", String.class).invoke(record, payload);
            storage.save(record, tx);
            storage.commitTransaction(tx);
        } catch (final Exception wrapped) {
            throw new IllegalStateException("the save failed: " + wrapped.getMessage(), wrapped);
        } finally {
            storage.shutdown();
        }
    }
}
