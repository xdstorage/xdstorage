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

package io.github.xdstorage.properties;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.lifecycle.AfterTry;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * W-4d MEMORY step 2 (docs/tasks/2.2.0/05): THE GATE-CONTRACT property — «скан над
 * кэпом ≡ скан без кэпа». The SEED-MODEL pattern (PROPTEST): every entity and every op
 * sequence is a pure function of the integer seed — the SAME seed drives TWO storages
 * (the arm A = cacheRecordsCap(10), the arm B = the default 0 = off) through identical
 * mixed waves (the fills, the evicting loads, the load-then-update rounds, the scans),
 * and after EVERY wave the two storages must answer identically: the field-by-field
 * loads, the scan sizes and the scan payloads. The arm A's cache evicts constantly (40
 * records over a cap of 10); every read that misses re-anchors to base+journal through
 * the step-2 reload — the property proves the re-anchored answer equals the uncapped
 * one.
 *
 * <p>The crash-semantics note (the task-13 protocol's honest scope): the cache is NEVER
 * durable — a crash loses only the in-memory cache contours, and the recovery reads
 * base+journal exactly as before the eviction existed (the flag changes no file on
 * disk); the existing kill-9 + replay-equivalence estates therefore cover the
 * crash-surface unchanged, and this property covers the live-reload surface.</p>
 */
public class PropEvictionEquivalenceTest {

    private final List<File> folders = new ArrayList<>();

    @AfterTry
    void cleanup() {
        for (final File dir : folders) {
            deleteRecursively(dir);
        }
        folders.clear();
    }

    private static void deleteRecursively(final File file) {
        final File[] contents = file.listFiles();
        if (contents != null) {
            for (final File f : contents) {
                deleteRecursively(f);
            }
            file.delete();
        }
    }

    /** The model: the entity = f(seed, index) — both arms build the IDENTICAL bodies. */
    private static PropIdEntity entityFor(final int seed, final int index) {
        final PropIdEntity e = new PropIdEntity();
        e.setId((long) (index + 1));
        e.setPayload("p" + seed + "-" + index + "-" + (seed * 31 + index) % 97);
        return e;
    }

    @Property(tries = 6)
    void evictionEquivalence_TheCappedArmAnswersLikeTheUncappedOne(@ForAll final int seed) throws Exception {
        final Random rnd = new Random(seed);
        final int entities = 40;
        final File dirA = new File("./target/pt-evict-a-" + System.nanoTime());
        final File dirB = new File("./target/pt-evict-b-" + System.nanoTime());
        folders.add(dirA);
        folders.add(dirB);

        final IXdFileStorage capped = XdStorageProvider.newOrGetFileStorage("evict-a-" + seed,
                dirA.getPath(), 64, FilesFormat.YAML,
                new XdStorageConfig.Builder().cacheRecordsCap(10).build());
        final IXdFileStorage plain = XdStorageProvider.newOrGetFileStorage("evict-b-" + seed,
                dirB.getPath(), 64, FilesFormat.YAML,
                new XdStorageConfig.Builder().build());
        try {
            // wave 1: the identical fill
            final Map<Long, String> model = new HashMap<>();
            final IXdStorageTransaction ta = capped.beginTransaction(60_000L);
            final IXdStorageTransaction tb = plain.beginTransaction(60_000L);
            for (int i = 0; i < entities; i++) {
                final PropIdEntity ea = entityFor(seed, i);
                final PropIdEntity eb = entityFor(seed, i);
                capped.save(ea, ta);
                plain.save(eb, tb);
                model.put(ea.getId(), ea.getPayload());
            }
            capped.commitTransaction(ta);
            plain.commitTransaction(tb);

            // the mixed waves: the load-then-update rounds (the capped arm's reads MISS the
            // evicted records — every read re-anchors to base+journal) + the scans
            for (int wave = 0; wave < 3; wave++) {
                final List<Long> touched = new ArrayList<>();
                for (int i = 0; i < 12; i++) {
                    final long id = 1L + rnd.nextInt(entities);
                    touched.add(id);
                    final String payload = "u" + seed + "-" + wave + "-" + i;
                    final IXdStorageTransaction ua = capped.beginTransaction(60_000L);
                    final IXdStorageTransaction ub = plain.beginTransaction(60_000L);
                    final PropIdEntity la = capped.load(PropIdEntity.class, id, ua);
                    final PropIdEntity lb = plain.load(PropIdEntity.class, id, ub);
                    assertNotNull(la, "the capped arm must re-load the evicted record " + id);
                    assertNotNull(lb, "the uncapped arm must have the record " + id);
                    assertEquals(lb.getPayload(), la.getPayload(),
                            "the arms diverge BEFORE the update of " + id);
                    la.setPayload(payload);
                    lb.setPayload(payload);
                    capped.update(la, ua);
                    plain.update(lb, ub);
                    capped.commitTransaction(ua);
                    plain.commitTransaction(ub);
                    model.put(id, payload);
                }
                // the scan equivalence: the sizes AND the payloads, field-by-field
                final IXdStorageTransaction sa = capped.beginTransaction(60_000L);
                final IXdStorageTransaction sb = plain.beginTransaction(60_000L);
                final List<PropIdEntity> allA = new ArrayList<>(
                        capped.load(PropIdEntity.class, o -> true, sa));
                final List<PropIdEntity> allB = new ArrayList<>(
                        plain.load(PropIdEntity.class, o -> true, sb));
                assertEquals(allB.size(), allA.size(),
                        "the scan sizes diverge after wave " + wave);
                final Map<Long, String> scanA = new HashMap<>();
                final Map<Long, String> scanB = new HashMap<>();
                for (final PropIdEntity e : allA) {
                    scanA.put(e.getId(), e.getPayload());
                }
                for (final PropIdEntity e : allB) {
                    scanB.put(e.getId(), e.getPayload());
                }
                assertEquals(scanB, scanA, "the scan payloads diverge after wave " + wave);
                // the model agreement: the visible state = the deterministic model
                assertEquals(model, scanA, "the capped arm diverged from the model after wave " + wave);
                capped.commitTransaction(sa);
                plain.commitTransaction(sb);
            }

            // the reopen equivalence: the closed-and-reopened capped arm = the uncapped one
            capped.shutdown();
            plain.shutdown();
            final IXdFileStorage cappedRe = XdStorageProvider.newOrGetFileStorage("evict-ar-" + seed,
                    dirA.getPath(), 64, FilesFormat.YAML,
                    new XdStorageConfig.Builder().cacheRecordsCap(10).build());
            final IXdStorageTransaction fr = cappedRe.beginTransaction(60_000L);
            final Map<Long, String> reopened = new HashMap<>();
            for (final PropIdEntity e : cappedRe.load(PropIdEntity.class, o -> true, fr)) {
                reopened.put(e.getId(), e.getPayload());
            }
            cappedRe.commitTransaction(fr);
            cappedRe.shutdown();
            assertEquals(model, reopened, "the reopened capped arm diverged from the model");
            assertTrue(Files.exists(dirA.toPath()), "the arm A folder survived");
        } finally {
            try {
                capped.shutdown();
            } catch (final Exception alreadyClosed) {
                // the reopen path closed it
            }
            try {
                plain.shutdown();
            } catch (final Exception alreadyClosed) {
                // symmetric
            }
        }
    }
}
