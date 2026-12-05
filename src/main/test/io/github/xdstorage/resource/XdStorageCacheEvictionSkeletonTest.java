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

import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.resource.cache.XdStorageCacheRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * W-4d MEMORY step 1 (docs/tasks/2.2.0/05): the eviction SKELETON's unit pins — the cap
 * is enforced over committed/unlocked records, the evictability pin test is exact, and
 * the cap=0 default keeps the machinery fully inert. The flag-on END-TO-END behavior
 * (a scan re-loads the evicted records from disk — the equivalence property) is the
 * step-2 half; this class pins the skeleton's mechanics at the cache level.
 */
@DisplayName("W-4d шаг 1: скелет вытеснения — cap соблюдается, пин точный, дефолт инертен")
public class XdStorageCacheEvictionSkeletonTest extends AbstractCacheResourceTest {

    private XdStorageResourceCache cappedCache;

    /** A committed record's body — the parse-loaded state (createReadRecord = committed). */
    public static class Blob {
        private final int id;

        public Blob(final int id) {
            this.id = id;
        }

        public int getId() {
            return id;
        }
    }

    @BeforeEach
    void setUpCappedCache() {
        // a SECOND cache with the cap ON: the locator's config carries cacheRecordsCap=5;
        // the id-field mock mirrors the abstract's (get(any()) = the object's hash as the id —
        // a real class-info would DROP the setter-less Blob fields, the known JavaBeans trap)
        final io.github.xdstorage.utils.XdStorageObjectIdField fieldMock =
                mock(io.github.xdstorage.utils.XdStorageObjectIdField.class);
        when(fieldMock.get(any())).thenAnswer(invocation -> (long) invocation.getArgument(0).hashCode());
        when(mockServices.getStorageConfig()).thenReturn(
                new XdStorageConfig.Builder().cacheRecordsCap(5).build());
        cappedCache = new XdStorageResourceCache(mockServices, Blob.class, fieldMock);
    }

    private List<Blob> blobs(final int n) {
        final List<Blob> result = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            result.add(new Blob(10_000 + i));
        }
        return result;
    }

    @Test
    @DisplayName("cap=5: 20 committed records -> the cache is trimmed to the cap")
    public void capIsEnforcedOverCommittedRecords() {
        cappedCache.fillCache((java.util.Collection<Object>) (java.util.Collection<?>) blobs(20));
        assertTrue(cappedCache.getObjectsCount() <= 5,
                "the eviction must trim the committed records to the cap, got " + cappedCache.getObjectsCount());
    }

    @Test
    @DisplayName("пин: committed-запись эвиктабельна; дефолтный кэш (cap=0) инертен")
    public void pinTestAndInertDefault() throws Exception {
        // the pin test: a parse-loaded record is committed => evictable; the pin lives on
        // the record (state == committed && no owner tx)
        final List<Blob> one = blobs(1);
        cappedCache.fillCache((java.util.Collection<Object>) (java.util.Collection<?>) one);
        final XdStorageCacheRecord record = cappedCache.createReadRecord(one.get(0));
        assertTrue(record.isEvictableCommitted(),
                "a parse-loaded (committed, owner-less) record must be evictable");

        // the default cache (cap=0 — the abstract's mock locator has no config) keeps
        // EVERY record: the inert default
        resourceCache.fillCache((java.util.Collection<Object>) (java.util.Collection<?>) blobs(20));
        assertEquals(20L, resourceCache.getObjectsCount(),
                "cap=0 (the default) must not evict anything — today's behavior");
    }

    @Test
    @DisplayName("эвикция не трогает свежие putIfAbsent поверх существующих id (first-writer-wins)")
    public void evictionKeepsFirstWriterWinsSemantics() {
        final List<Blob> first = blobs(6);     // 6 records over the cap=5
        cappedCache.fillCache((java.util.Collection<Object>) (java.util.Collection<?>) first);
        final long afterFirst = cappedCache.getObjectsCount();
        assertTrue(afterFirst <= 5, "the cap enforced after the first fill");

        // the re-fill of the SAME ids: putIfAbsent keeps the existing records; the size
        // must not grow and must stay within the cap
        cappedCache.fillCache((java.util.Collection<Object>) (java.util.Collection<?>) first);
        assertEquals(afterFirst, cappedCache.getObjectsCount(),
                "the putIfAbsent path must not double-insert; the size stays capped");
        assertNotNull(cappedCache, "the cache survives the eviction passes");
        assertFalse(cappedCache.getObjectsCount() < 0);
    }
}
