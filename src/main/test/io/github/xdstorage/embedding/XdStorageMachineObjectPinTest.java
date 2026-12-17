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

package io.github.xdstorage.embedding;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 53 MACHINEOBJ (docs/tasks/2.3.0/53): the machine-object flag pins.
 * A class marked {@code @XdStorageMachineObject} is the engine-internal
 * machinery, not the user graph: the cascade does not descend from/to it,
 * the FK registry skips its relations, the FK engine skips its objects.
 * The user's save/load/reopen of a graph pointing AT a machine object must
 * keep working (the machine = a plain serialized field from the user's
 * perspective), and the REGULAR FK graphs must stay untouched.
 *
 * <p>Red-before discipline: the pins 2-3 fail on the unfixed engine (the FK
 * files ARE created and the cascade DOES rewrite the machine resource); the
 * pins 1/4 are the working-contract controls (green before and after).
 */
@DisplayName("53 MACHINEOBJ: the machine class opts out of the cascade and the FK")
public class XdStorageMachineObjectPinTest {

    @TempDir
    Path tmp;

    private IXdFileStorage open(final Path folder) {
        return XdStorageProvider.newOrGetFileStorage("mo53-" + System.nanoTime(),
                folder.toString(), 128, FilesFormat.YAML);
    }

    /** Pin 1 «machine-graph-survives»: the user graph pointing at a machine
     * object saves, loads and survives the reopen (the machine's lifecycle =
     * the explicit save; the cascade skip must not lose the user's graph). */
    @Test
    @DisplayName("pin 1: the owner graph with a machine child survives save/reopen/load")
    public void machineGraphSurvives() throws Exception {
        final Path db = tmp.resolve("pin1");
        IXdFileStorage storage = open(db);

        final XdMachineFixture machine = new XdMachineFixture();
        machine.setPayload("the machinery payload");

        final XdMachineOwner owner = new XdMachineOwner();
        owner.setName("owner-1");
        owner.getMachines().add(machine);

        IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        storage.save(machine, tx);
        storage.save(owner, tx);
        tx.commit();
        final Long ownerId = owner.getId();
        final Long machineId = machine.getId();
        assertNotNull(machineId, "the explicit machine save must generate the id");
        shutdownQuietly(storage);

        storage = open(db);
        try {
            final IXdStorageTransaction vtx = storage.beginTransaction(60_000L);
            final XdMachineOwner loaded = storage.load(XdMachineOwner.class, ownerId, vtx);
            assertNotNull(loaded, "the owner must load after the reopen");
            assertEquals("owner-1", loaded.getName());
            assertEquals(1, loaded.getMachines().size(),
                    "the owner's AutoSave collection must hydrate the machine child");
            // the collection element = the id-only REFERENCE STUB (the engine's
            // contract: the parent's record carries the child's id; the full
            // record loads by its own id) — the stub's id must point at the machine
            assertEquals(machineId, loaded.getMachines().get(0).getId(),
                    "the hydrated machine stub must carry the machine's id");
            final XdMachineFixture direct = storage.load(XdMachineFixture.class, machineId, vtx);
            assertNotNull(direct, "the machine resource must be loadable by its own id");
            assertEquals("the machinery payload", direct.getPayload(),
                    "the machine field must load intact from the user's perspective");
            storage.commitTransaction(vtx);
        } finally {
            shutdownQuietly(storage);
        }
    }

    /** Pin 2 «no-fk-files»: after the save the folder carries NO FK B-tree
     * resources for the owner→machine relation (the registry skips the
     * machine side — no pairs, no trees). */
    @Test
    @DisplayName("pin 2: no foreign-key B-tree files are created for the machine relation")
    public void noFkFiles() throws Exception {
        final Path db = tmp.resolve("pin2");
        IXdFileStorage storage = open(db);

        final XdMachineFixture machine = new XdMachineFixture();
        machine.setPayload("p2");
        final XdMachineOwner owner = new XdMachineOwner();
        owner.setName("owner-2");
        owner.getMachines().add(machine);

        IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        storage.save(machine, tx);
        storage.save(owner, tx);
        tx.commit();
        shutdownQuietly(storage);

        final List<String> fkFiles = filesContaining(db, "foreign_key");
        assertTrue(fkFiles.isEmpty(),
                "no FK B-tree files may exist for the machine relation, found: " + fkFiles);
    }

    /** Pin 3 «no-cascade-descend»: updating the owner must NOT rewrite the
     * machine resource (the cascade does not descend into the machine child;
     * the mtime probe before/after). */
    @Test
    @DisplayName("pin 3: the owner update does not rewrite the machine resource")
    public void noCascadeDescend() throws Exception {
        final Path db = tmp.resolve("pin3");
        IXdFileStorage storage = open(db);

        final XdMachineFixture machine = new XdMachineFixture();
        machine.setPayload("p3");
        final XdMachineOwner owner = new XdMachineOwner();
        owner.setName("owner-3");
        owner.getMachines().add(machine);

        IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        storage.save(machine, tx);
        storage.save(owner, tx);
        tx.commit();
        // SETTLE: the shutdown checkpoint folds the first save's journals — the
        // snapshot must see the settled state, or the fold (not the update)
        // would be the mtime delta (the first red run caught exactly that)
        shutdownQuietly(storage);

        // the mtime snapshot of the machine's DATA files, BEFORE the owner update
        final Path machineData = db.resolve("data").resolve("XdMachineFixture");
        final Map<String, Long> before = mtimesOf(machineData, "");

        // THE TRAP THIS PIN MUST NOT MISS: a LOADED owner's AutoSave collection
        // holds untouched REFERENCE STUBS, and the cascade skips the stubs by
        // design — the probe would be vacuous. The update rides the ORIGINAL
        // owner instance (its collection carries the LIVE machine object), so
        // the cascade genuinely walks a real child: pre-fix it upserts the
        // machine (the file gets rewritten); post-fix it skips the machine.
        storage = open(db);
        tx = storage.beginTransaction(60_000L);
        owner.setName("owner-3-renamed");
        storage.update(owner, tx);
        tx.commit();
        shutdownQuietly(storage);

        final Map<String, Long> after = mtimesOf(machineData, "");
        assertFalse(before.isEmpty(), "the machine data files must exist after the first save");
        assertEquals(before, after,
                "the owner update must not touch the machine resource (the cascade skip)");
    }

    /** Pin 4 «fk-neighbour-unaffected»: the REGULAR FK pair keeps working
     * exactly as before — the FK files are created and the graph loads. */
    @Test
    @DisplayName("pin 4: the regular FK neighbour pair is unaffected by the machine flag")
    public void fkNeighbourUnaffected() throws Exception {
        final Path db = tmp.resolve("pin4");
        IXdFileStorage storage = open(db);

        final XdFkNeighbourParent parent = new XdFkNeighbourParent();
        parent.setName("neighbour");
        final XdFkNeighbourChild child = new XdFkNeighbourChild();
        child.setTitle("the child");
        child.setParent(parent);
        parent.getChildren().add(child);

        IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        storage.save(parent, tx);
        tx.commit();
        final Long parentId = parent.getId();
        final Long childId = child.getId();
        assertNotNull(childId, "the cascade must have saved the child and backfilled its id");
        shutdownQuietly(storage);

        // the FK machinery must still create the pair trees for the REGULAR pair
        final List<String> fkFiles = filesContaining(db, "foreign_key");
        assertFalse(fkFiles.isEmpty(),
                "the regular FK pair must still get its FK B-tree files");
        assertTrue(fkFiles.stream().anyMatch(f -> f.contains("Neighbour")),
                "the FK files must belong to the neighbour pair, found: " + fkFiles);

        storage = open(db);
        try {
            final IXdStorageTransaction vtx = storage.beginTransaction(60_000L);
            final XdFkNeighbourParent loaded = storage.load(XdFkNeighbourParent.class, parentId, vtx);
            assertNotNull(loaded);
            assertEquals(1, loaded.getChildren().size(),
                    "the regular FK child must hydrate after the reopen");
            assertEquals(childId, loaded.getChildren().get(0).getId(),
                    "the hydrated child stub must carry the child's id");
            // the full record loads by its own id (the collection element = the stub)
            final XdFkNeighbourChild loadedChild =
                    storage.load(XdFkNeighbourChild.class, childId, vtx);
            assertNotNull(loadedChild, "the regular FK child must be loadable by its own id");
            assertEquals("the child", loadedChild.getTitle());
            storage.commitTransaction(vtx);
        } finally {
            shutdownQuietly(storage);
        }
    }

    // ------------------------------------------------------------------
    // the file probes (the disk truth — the round-trip revealer method)
    // ------------------------------------------------------------------

    private List<String> filesContaining(final Path root, final String needle) throws IOException {
        final List<String> hits = new ArrayList<>();
        if (!Files.isDirectory(root)) {
            return hits;
        }
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) {
                if (file.getFileName().toString().contains(needle)) {
                    hits.add(file.toString());
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return hits;
    }

    private Map<String, Long> mtimesOf(final Path root, final String needle) throws IOException {
        final Map<String, Long> mtimes = new LinkedHashMap<>();
        if (!Files.isDirectory(root)) {
            return mtimes;
        }
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) {
                if (needle.isEmpty() || file.getFileName().toString().contains(needle)) {
                    try {
                        mtimes.put(file.toString(), Files.getLastModifiedTime(file).toMillis());
                    } catch (final IOException ignored) {
                        // the unreadable file stays out of the snapshot
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return mtimes;
    }

    private void shutdownQuietly(final IXdFileStorage storage) {
        try {
            storage.shutdown();
        } catch (final Throwable ignored) {
        }
    }
}