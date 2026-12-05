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

import io.github.xdstorage.BinFeasEntity;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.IXdStoragePredicate;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * THE REOPEN-CYCLE DURABILITY PIN (the user's ask, 2026-12-05): even after the FIFTH
 * close→open of the same storage the data is preserved and reads correctly — every
 * cycle verifies the FULL record set field-by-field, not a spot check. The arc also
 * pins the deeper contract on top of the plain persistence: a WRITE performed after a
 * reopen (the cycle 3's update + insert) must survive the NEXT two close→open cycles —
 * the mutated record keeps its new field values and the inserted record joins the
 * count from cycle 4 onward.
 *
 * <p>The default configuration rides the whole way (the commit journaling on, the
 * atomicCommits on): every cycle closes through the shutdown checkpoint and reopens
 * through the base files + the journal replay. The entity = the deterministic
 * {@link BinFeasEntity#BinFeasEntity(String, int)} — the expected fields are a pure
 * function of the seed, so the comparator asserts every persisted field, the tags
 * list included.</p>
 */
@DisplayName("5 циклов закрытия-открытия: данные сохраняются и читаются целиком, "
        + "запись после reopen переживает следующие циклы")
public class XdStorageReopenCyclePersistencePinTest {

    private static final int RECORDS = 120;
    private static final int CYCLES = 5;
    private static final int MUTATION_CYCLE = 3;   // 1-based: the update+insert ride cycle 3
    private static final String MUTATED_ID = "e50";
    private static final int MUTATED_NEW_SEED = 950;
    private static final String INSERTED_ID = "e200";
    private static final int INSERTED_SEED = 200;

    @TempDir
    Path folder;

    @Test
    @DisplayName("fill → 5 × (open → полная сверка → [мутация в 3-м] → close): "
            + "всё на месте после каждого reopen")
    public void fiveReopenCycles_DataSurvivesEveryReopen_WithAMidwayMutation() throws Exception {
        final String storageName = "reopen-cycle-" + System.nanoTime();
        final Map<String, BinFeasEntity> expected = new HashMap<>();
        for (int i = 0; i < RECORDS; i++) {
            expected.put("e" + i, new BinFeasEntity("e" + i, i));
        }

        // ── the fill: one transaction, then the first close
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(storageName + "-fill", folder.toString(),
                64);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            for (final BinFeasEntity e : expected.values()) {
                storage.save(e, tx);
            }
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }

        // ── the five close→open cycles; every cycle checks EVERY record, EVERY field
        for (int cycle = 1; cycle <= CYCLES; cycle++) {
            storage = XdStorageProvider.newOrGetFileStorage(storageName + "-cycle-" + cycle, folder.toString(),
                    64);
            try {
                final IXdStorageTransaction tx = storage.beginTransaction();

                // the full read: the count and the field-by-field integrity
                final java.util.Collection<BinFeasEntity> loaded = storage.load(BinFeasEntity.class,
                        (IXdStoragePredicate<BinFeasEntity>) o -> true, tx);
                final int expectedCount = expected.size();
                assertEquals(expectedCount, loaded.size(),
                        "cycle " + cycle + ": the record count changed across the reopen");
                for (final BinFeasEntity actual : loaded) {
                    final BinFeasEntity expectedEntity = expected.get(actual.getId());
                    assertNotNull(expectedEntity, "cycle " + cycle + ": an unexpected record " + actual.getId());
                    assertEntityEquals(expectedEntity, actual, "cycle " + cycle + ", record " + actual.getId());
                }

                // the by-id reads serve the same integrity through the keyed path
                for (final String id : new String[]{"e0", "e17", "e50", "e119", INSERTED_ID}) {
                    final BinFeasEntity byId = storage.load(BinFeasEntity.class, id, tx);
                    if (expected.containsKey(id)) {
                        assertNotNull(byId, "cycle " + cycle + ": the by-id read missed " + id);
                        assertEntityEquals(expected.get(id), byId, "cycle " + cycle + ", the by-id read " + id);
                    }
                }

                // the midway mutation: an update + an insert land after a REOPEN (cycle 3)
                if (cycle == MUTATION_CYCLE) {
                    final BinFeasEntity mutated = new BinFeasEntity(MUTATED_ID, MUTATED_NEW_SEED);
                    storage.update(mutated, tx);   // the existing record: the UPDATE, not the insert
                    expected.put(MUTATED_ID, mutated);
                    final BinFeasEntity inserted = new BinFeasEntity(INSERTED_ID, INSERTED_SEED);
                    storage.save(inserted, tx);
                    expected.put(INSERTED_ID, inserted);
                }

                storage.commitTransaction(tx);
            } finally {
                storage.shutdown();
            }
        }
    }

    /** The field-by-field comparator: every persisted field of the deterministic fixture. */
    private static void assertEntityEquals(final BinFeasEntity expected, final BinFeasEntity actual,
                                           final String what) {
        assertEquals(expected.getId(), actual.getId(), what + ": id");
        assertEquals(expected.getName(), actual.getName(), what + ": name");
        assertEquals(expected.getCategory(), actual.getCategory(), what + ": category");
        assertEquals(expected.getRegion(), actual.getRegion(), what + ": region");
        assertEquals(expected.getComment(), actual.getComment(), what + ": comment");
        assertEquals(expected.getAmountA(), actual.getAmountA(), what + ": amountA");
        assertEquals(expected.getAmountB(), actual.getAmountB(), what + ": amountB");
        assertEquals(expected.getQuantity(), actual.getQuantity(), what + ": quantity");
        assertEquals(expected.getRatio(), actual.getRatio(), what + ": ratio");
        assertEquals(expected.getActive(), actual.getActive(), what + ": active");
        assertEquals(new ArrayList<>(expected.getTags()), new ArrayList<>(actual.getTags()),
                what + ": tags");
    }
}
