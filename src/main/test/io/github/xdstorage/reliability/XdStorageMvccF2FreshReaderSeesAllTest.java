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

package io.github.xdstorage.reliability;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 38 MVCC-F2 (docs/tasks/2.3.0/38): the REPORTED claim — in SNAPSHOT (the DEFAULT
 * isolation) the committed updates are lost: 313–318 of 320 observed. THE
 * INDEPENDENT REPRO: 320 committed single-field updates, then a FRESH reader (the
 * snapshot begun AFTER every commit) must observe the FULL final state. THE OUTCOME
 * decides the triage: the loss materializes (the defect) or the fresh reader sees
 * 320/320 (the refutation — the reported shape = the stale-reader expectation).
 */
@DisplayName("38 MVCC-F2: a fresh SNAPSHOT reader after 320 committed updates sees all 320")
public class XdStorageMvccF2FreshReaderSeesAllTest {

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class F2Counter {
        @XdStorageObjectId
        private Long id;
        private String name;
        private long value;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getName() { return name; }
        public void setName(final String name) { this.name = name; }
        public long getValue() { return value; }
        public void setValue(final long value) { this.value = value; }
    }

    @TempDir
    Path temp;

    @Test
    @DisplayName("320 подтверждённых обновлений → свежий SNAPSHOT-ридер видит все финальные значения")
    public void freshSnapshotReaderSeesAllCommittedUpdates() throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("f2-"
                + System.nanoTime(), temp.resolve("db").toString(), XdStorageConfig.builder().build());

        // THE SETUP: the 8 counter records.
        final IXdStorageTransaction setup = storage.beginTransaction(60_000L);
        try {
            for (int n = 0; n < 8; ++n) {
                final F2Counter counter = new F2Counter();
                counter.setId((long) n + 1);
                counter.setName("counter-" + n);
                counter.setValue(0);
                storage.save(counter, setup);
            }
            storage.commitTransaction(setup);
        } catch (final Exception setupFailure) {
            storage.rollbackTransaction(setup);
            throw setupFailure;
        }

        // THE 320 COMMITTED UPDATES: the 40 rounds × the 8 records, each = its own
        // committed transaction (the reported shape: the many small committed updates).
        for (int round = 0; round < 40; ++round) {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                for (int n = 0; n < 8; ++n) {
                    final F2Counter counter = storage.load(F2Counter.class, (long) n + 1, tx);
                    counter.setValue(counter.getValue() + 1);
                    storage.update(counter, tx);
                }
                storage.commitTransaction(tx);
            } catch (final Exception roundFailure) {
                storage.rollbackTransaction(tx);
                throw roundFailure;
            }
        }

        // THE FRESH SNAPSHOT READER: begun AFTER every commit — the FULL final state.
        final IXdStorageTransaction fresh = storage.beginTransaction(60_000L);
        try {
            long total = 0;
            for (int n = 0; n < 8; ++n) {
                final F2Counter counter = storage.load(F2Counter.class, (long) n + 1, fresh);
                assertEquals(40, counter.getValue(),
                        "the counter-" + n + " = all 40 rounds applied");
                total += counter.getValue();
            }
            assertEquals(320, total, "the fresh reader sees all 320 committed updates");
            storage.rollbackTransaction(fresh);
        } catch (final Exception freshFailure) {
            storage.rollbackTransaction(fresh);
            throw freshFailure;
        }
        storage.shutdown();
    }
}
