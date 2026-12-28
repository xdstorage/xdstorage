package io.github.xdstorage;

import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectFieldProperties;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.idgeneration.XdStorageIdGeneratorType;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE ID ALLOCATOR INCIDENT PINS (task 2.4.0/16, the live incident 2026-12-28):
 *
 * 1. THE CLASSPATH-TOLERANT FILL — a Hi-Lo counter row for a class absent from THIS
 *    JVM's classpath (the counter's id field holds a Class object resolved by name at
 *    the parse; the unknown name parses to null) must not NPE the resource-cache fill.
 *    The live damage: one taskmgr.model.Task counter row made the whole base unwritable
 *    from any JVM without the task-manager classes (the deterministic 5/5 NPE).
 *
 * 2. THE STALE-COUNTER-AWARE ALLOCATION — the handed-out ids must be verified against
 *    the live fold-in-memory occupancy before they land. The live damage: a fresh
 *    process re-served the batch the previous process had not persisted in its counter
 *    record, and the cascade upsert destroyed two documents' bodies (the paragraph id
 *    collisions 102/109).
 */
@DisplayName("2.4.0/16: the id allocator incident — the tolerant fill + the occupancy-verified allocation")
public class XdStorageIdAllocatorIncidentPinTest {

    @TempDir
    Path temp;

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class AllocProbe {
        @XdStorageObjectId
        @XdStorageObjectFieldProperties(idGeneratorType = XdStorageIdGeneratorType.DATABASE_GENERATOR)
        private Long id;
        private String tag;

        public Long getId() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }

        public String getTag() {
            return tag;
        }

        public void setTag(String tag) {
            this.tag = tag;
        }
    }

    private Path counterFile() {
        return temp.resolve("db").resolve("structure").resolve("XdStorageLongIdCounterRecord.yaml");
    }

    private static final String COUNTER_ROW_TEMPLATE =
            "  - object:\n"
            + "    class: 'io.github.xdstorage.idgeneration.XdStorageLongIdCounterRecord'\n"
            + "    fields:\n"
            + "      - field:\n"
            + "        name: 'cl'\n"
            + "        type: 'java.lang.Class'\n"
            + "        value: '%s'\n"
            + "      - field:\n"
            + "        name: 'counter'\n"
            + "        type: 'java.lang.Long'\n"
            + "        value: '%s'\n";

    private Long saveProbe(final String name, final String tag) throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                name, temp.resolve("db").toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final AllocProbe probe = new AllocProbe();
            probe.setTag(tag);
            storage.save(probe, tx);
            storage.commitTransaction(tx);
            return probe.getId();
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("a counter row for a class off this JVM's classpath does not poison the fill")
    public void foreignCounterRowDoesNotPoisonFill() throws Exception {
        // the seed: one honest save = the counter file appears with the AllocProbe row
        final Long firstId = saveProbe("alloc-pin-a", "seed");
        assertNotNull(firstId, "the seed save lands");
        assertTrue(Files.exists(counterFile()), "the counter file created");

        // the fixture: append the foreign-class counter row (the task-manager's ghost)
        final String poisoned = new String(Files.readAllBytes(counterFile()), StandardCharsets.UTF_8)
                + String.format(COUNTER_ROW_TEMPLATE, "com.off.classpath.GhostEntity", "50");
        Files.write(counterFile(), poisoned.getBytes(StandardCharsets.UTF_8));

        // the fresh process equivalent: the NEW storage instance re-prepares the structure
        // resource and parses the poisoned row — the fill must skip it, the save must land
        final Long secondId = saveProbe("alloc-pin-b", "after-the-foreign-row");
        assertNotNull(secondId, "the save survives the foreign counter row (task 16 fix)");
        assertTrue(secondId > 0, "the id allocated: " + secondId);
    }

    @Test
    @DisplayName("a stale counter candidate skips the occupied ids (no silent overwrite)")
    public void staleCounterCandidateSkipsOccupiedIds() throws Exception {
        // the seed: R1 lands with the id 1 (the fresh base), the counter says the batch top
        final Long firstId = saveProbe("alloc-pin-c", "first");
        assertNotNull(firstId, "the first save lands");

        // the fixture: rewind the persisted counter to the stale value (the previous
        // process died before persisting its batch — the incident's exact shape)
        final String original = new String(Files.readAllBytes(counterFile()), StandardCharsets.UTF_8);
        final String stale = original.replaceAll(
                "(- field:\\s*\n\\s*name: 'cl'\\s*\n\\s*type: 'java.lang.Class'\\s*\n\\s*value: '[^']*"
                        + "XdStorageIdAllocatorIncidentPinTest\\$AllocProbe'\\s*\n\\s*- field:\\s*\n"
                        + "\\s*name: 'counter'\\s*\n\\s*type: 'java.lang.Long'\\s*\n\\s*value: ')\\d+(')",
                "$10$2");
        assertTrue(!stale.equals(original), "the counter rewound in the fixture");
        Files.write(counterFile(), stale.getBytes(StandardCharsets.UTF_8));

        // the fresh process: the stale counter hands out the OCCUPIED candidate — the
        // allocation must verify the live occupancy and skip past it (the incident's
        // fix), never silently overwrite the existing record
        final Long secondId = saveProbe("alloc-pin-d", "second");
        assertNotNull(secondId, "the second save lands");
        assertNotEquals(firstId, secondId,
                "the stale counter candidate must be skipped, not overwrite the occupied id");

        // both records readable — nothing destroyed
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "alloc-pin-verify", temp.resolve("db").toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final AllocProbe r1 = storage.load(AllocProbe.class, firstId, tx);
            final AllocProbe r2 = storage.load(AllocProbe.class, secondId, tx);
            storage.commitTransaction(tx);
            assertNotNull(r1, "the first record intact");
            assertNotNull(r2, "the second record intact");
            assertTrue("first".equals(r1.getTag()) && "second".equals(r2.getTag()),
                    "both bodies intact — no overwrite");
        } finally {
            storage.shutdown();
        }
    }
}
