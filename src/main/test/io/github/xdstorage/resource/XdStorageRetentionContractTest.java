/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR
 * CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package io.github.xdstorage.resource;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * W-4d MEMORY step 3 (docs/tasks/2.2.0/05): THE RETENTION CONTRACT pins — on the LAST
 * transaction release of an eviction-active data resource the cache contour drops
 * entirely (the bodies stay durable in base+journal) and the next transaction
 * re-prepares from disk through the same idempotent open machinery. The resource OBJECT
 * stays registered (the R-55 keep-alive — no re-creation, no two-reality races). The
 * default (cacheRecordsCap=0) keeps today's exact behavior: the contour never drops.
 */
@DisplayName("W-4d шаг 3: retention-контракт — контур опускается на последнем release, re-prepare восстанавливает")
public class XdStorageRetentionContractTest {

    private static final int N = 30;   // 30 records over the cap of 10 — the eviction active

    @TempDir
    Path folder;

    private void fill(final IXdFileStorage storage) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        for (int i = 1; i <= N; i++) {
            final RetentionEntity e = new RetentionEntity();
            e.setId((long) i);
            e.setPayload("p" + i);
            storage.save(e, tx);
        }
        storage.commitTransaction(tx);
    }

    /**
     * Reaches the class's DATA resource through the real machinery (the tx manager
     * exposes the services; the resources manager locks the class resource — the SAME
     * registration the transaction release decrements) and returns it for the
     * cache-size probe.
     */
    private static io.github.xdstorage.resource.XdStorageResource lockForProbe(final IXdFileStorage storage)
            throws Exception {
        final io.github.xdstorage.utils.XdStorageClassInfo clInfo =
                io.github.xdstorage.utils.XdStorageObjectUtils.getClassInfo(RetentionEntity.class);
        final io.github.xdstorage.resource.XdStorageAbstractResourcesManager manager =
                (io.github.xdstorage.resource.XdStorageAbstractResourcesManager) ((io.github.xdstorage.transaction
                        .XdStorageTransactionManager)
                        storage.getTransactionManager()).getServices().getResourcesManager();
        final io.github.xdstorage.resource.IXdStorageResourceObject<?> resourceObject =
                manager.findRegisteredResource(clInfo);
        return resourceObject == null ? null : (io.github.xdstorage.resource.XdStorageResource) resourceObject;
    }

    @Test
    @DisplayName("cap on: последний release опускает контур; следующий tx re-prepares и видит все N; reopen — все N")
    public void theContourDropsOnTheLastRelease_AndTheNextTransactionReprepares() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("retention-" + System.nanoTime(),
                folder.toString(), 64, FilesFormat.YAML,
                new XdStorageConfig.Builder().cacheRecordsCap(10).build());
        try {
            fill(storage);

            // tx A: a read (the resource prepared — the cache holds the records)
            final IXdStorageTransaction readA = storage.beginTransaction(60_000L);
            final RetentionEntity first = storage.load(RetentionEntity.class, 1L, readA);
            assertNotNull(first, "the record must load after the fill");
            assertEquals("p1", first.getPayload());

            // the resource's cache size BEFORE the release: the prepared contour (capped at 10);
            // the resource is reached through the REAL manager (the tx manager exposes the
            // services; the lockResource registers the acquisition the release decrements)
            final io.github.xdstorage.resource.XdStorageResource resource = lockForProbe(storage);
            assertNotNull(resource, "the data resource must be reachable for the probe");
            assertTrue(resource.getObjectsCount() > 0, "the prepared cache contour holds records");

            // the release of tx A = the LAST release → the retention drops the contour
            storage.commitTransaction(readA);
            assertEquals(0L, resource.getObjectsCount(),
                    "the retention contract: the last release drops the cache contour entirely");

            // tx B: the re-prepare from base+journal restores the WHOLE view
            final IXdStorageTransaction readB = storage.beginTransaction(60_000L);
            final List<RetentionEntity> all = new ArrayList<>(
                    storage.load(RetentionEntity.class, o -> true, readB));
            assertEquals(N, all.size(), "the re-prepared view must hold all " + N + " records");
            for (final RetentionEntity e : all) {
                assertEquals("p" + e.getId(), e.getPayload(), "the re-prepared body of " + e.getId());
            }
            storage.commitTransaction(readB);

            // the durable invariant: the shutdown + the reopen hold everything
            storage.shutdown();
        } finally {
            try {
                storage.shutdown();
            } catch (final Exception alreadyClosed) {
                // the main path closed it
            }
        }
        final IXdFileStorage reopened = XdStorageProvider.newOrGetFileStorage("retention-re-" + System.nanoTime(),
                folder.toString(), 64, FilesFormat.YAML,
                new XdStorageConfig.Builder().cacheRecordsCap(10).build());
        try {
            final IXdStorageTransaction tx = reopened.beginTransaction(60_000L);
            assertEquals(N, reopened.load(RetentionEntity.class, o -> true, tx).size(),
                    "the reopened folder holds all " + N + " records (the retention changed nothing durable)");
            reopened.commitTransaction(tx);
        } finally {
            reopened.shutdown();
        }
    }

    @Test
    @DisplayName("cap off (дефолт): release НЕ опускает контур — сегодняшнее поведение без изменений")
    public void theDefaultKeepsTheContour() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("retention-off-" + System.nanoTime(),
                folder.resolve("off").toString(), 64, FilesFormat.YAML,
                new XdStorageConfig.Builder().build());
        try {
            fill(storage);
            final IXdStorageTransaction read = storage.beginTransaction(60_000L);
            assertNotNull(storage.load(RetentionEntity.class, 1L, read));
            final io.github.xdstorage.resource.XdStorageResource resource = lockForProbe(storage);
            final long before = resource.getObjectsCount();
            assertTrue(before > 0, "the prepared contour holds records");
            storage.commitTransaction(read);
            assertEquals(before, resource.getObjectsCount(),
                    "the default (cap=0): the contour survives the release — today's behavior");
        } finally {
            storage.shutdown();
        }
    }
}
