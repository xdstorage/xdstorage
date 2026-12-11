package io.github.xdstorage.reliability;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.entities.BulkIndexedRecord;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BULKINDEX (docs/tasks/2.3.0/32): ONE transaction with a multi-node-volume bulk save
 * (71 records > t=64) of an entity with a DECLARED SEARCH INDEX, then commit, then a
 * clean shutdown — the next open must serve the indexed query. THE BUG: the index tree
 * file lands TORN (the header truncated mid-field, no EOF sentinel) and the indexed
 * query dies with the invalid-state exception — while the node records fold fine and
 * the small volumes (2 records = the single-node tree) fold clean.
 */
@DisplayName("BULKINDEX: the bulk tx + the declared index must survive the reopen with a working tree")
public class XdBulkIndexTreeTest {

    @TempDir
    Path folder;

    private static final int VOLUME = 71; // t=64 → the tree splits into 2+ nodes

    private void fill(final Path db, final boolean daemonWorkers) throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(uuidSuffix(db),
                db.toString(), 128, FilesFormat.YAML,
                XdStorageConfig.builder().daemonWorkerThreads(daemonWorkers).build());
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(120_000L);
            for (int i = 1; i <= VOLUME; i++) {
                storage.save(new BulkIndexedRecord("tag-" + i, "payload-" + i), tx);
            }
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    private static String uuidSuffix(final Path db) {
        return "bulk-" + Integer.toHexString(db.hashCode()) + "-" + System.nanoTime();
    }

    @Test
    @DisplayName("THE BUG (32 BULKINDEX): the daemon-worker exit loses the async index-tree write — the torn tree")
    public void theDaemonExitTearsTheTree(@TempDir Path daemonWork) throws Exception {
        final Path db = daemonWork.resolve("daemon-db");
        // the same fill, but the storage runs the DAEMON worker pool — the shape every
        // CLI surface (the importer, the sidecar, the MCP) opens with
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("bulk-daemon-" + uuidSuffix(daemonWork),
                db.toString(), 128, FilesFormat.YAML,
                XdStorageConfig.builder().daemonWorkerThreads(true).build());
        final IXdStorageTransaction tx = storage.beginTransaction(120_000L);
        for (int i = 1; i <= VOLUME; i++) {
            storage.save(new BulkIndexedRecord("tag-" + i, "payload-" + i), tx);
        }
        storage.commitTransaction(tx);
        storage.shutdown();

        // the reopen must serve — today the torn tree dies here (the red)
        final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage(
                "bulk-daemon-ro-" + uuidSuffix(daemonWork), db.toString(), 128, FilesFormat.YAML,
                XdStorageConfig.builder().daemonWorkerThreads(true).build());
        try {
            final IXdStorageTransaction tx2 = reopened.beginTransaction(60_000L);
            final Collection<BulkIndexedRecord> found = reopened.load(BulkIndexedRecord.class, "by_tag",
                    new io.github.xdstorage.search.query.XdStorageSearchQuery(
                            new io.github.xdstorage.search.query.XdStoragePrimaryCriterion(
                                    io.github.xdstorage.search.query.IXdStorageCriterionOperator.EQUALS,
                                    "tag-7"), null), tx2);
            assertEquals(1, found.size(), "the indexed query serves the record after the clean close");
            reopened.rollbackTransaction(tx2);
        } finally {
            reopened.shutdown();
        }
    }

    @Test
    @DisplayName("the bulk tx + the declared index → the reopen serves the indexed query")
    public void theBulkTxSurvivesTheReopenWithAWorkingTree(@TempDir Path work) throws Exception {
        final Path db = work.resolve("bulk-db");
        fill(db, false);

        // THE EVIDENCE CAPTURE: the tree file state right after the clean close
        final Path treeFile = db.resolve("indexes").resolve("XdStorageBTree")
                .resolve("XdStorageBTree-BulkIndexedRecord-by_tag.yaml");
        assertTrue(Files.isRegularFile(treeFile), "the tree header file must exist");
        final String tree = new String(Files.readAllBytes(treeFile), StandardCharsets.UTF_8);
        // the file-level health: the truncation signature (the bug tears the header mid-field)
        assertTrue(tree.contains("firstLeaf"), "the tree header content must be present");
        // the opened instance must serve the indexed query
        final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage(
                uuidSuffix(db), db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = reopened.beginTransaction(60_000L);
            final Collection<BulkIndexedRecord> found = reopened.load(BulkIndexedRecord.class, "by_tag",
                    new io.github.xdstorage.search.query.XdStorageSearchQuery(
                            new io.github.xdstorage.search.query.XdStoragePrimaryCriterion(
                                    io.github.xdstorage.search.query.IXdStorageCriterionOperator.EQUALS,
                                    "tag-7"), null), tx);
            assertEquals(1, found.size(), "the indexed query serves exactly the matching record");
            assertEquals("tag-7", found.iterator().next().getTag());
            assertEquals(VOLUME, reopened.load(BulkIndexedRecord.class, tx).size(),
                    "the load-all also serves (the tree and the data agree)");
            reopened.rollbackTransaction(tx);
        } finally {
            reopened.shutdown();
        }
    }
}
