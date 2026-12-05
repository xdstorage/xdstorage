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

package io.github.xdstorage.readsnap;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.entities.XdGalaxy;
import io.github.xdstorage.entities.XdUniverse;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * READSNAP (docs/tasks/2.2.0/22): THE BYPASS PIN — the alias-channel instrument.
 *
 * <p>The channel: a staged-and-rolled-back record whose canonical was mutated in place
 * (the wrapper's {@code setGalaxies} writes through to the canonical) must be restored
 * to the pre-transaction content by the rollback ({@code fillObject(prevSnapshot,
 * canonical)} in {@code XdStorageCacheRecord}). THE INSTRUMENT IS THE HELD WRAPPER: a
 * fresh reload re-materializes from the committed files and MASKS the corruption — the
 * wrapper held across the rollback delegates to the canonical and shows the truth.</p>
 *
 * <p>RED-BEFORE proven 2026-12-03 on main (both arms, the stash-run): the restore arguments
 * are REVERSED per the util's convention (the SECOND argument donates INTO the first —
 * {@code fillObject(prevSnapshot, object)} lets the mutated canonical overwrite the
 * snapshot), so the content restore has been inert since it landed; the same-session
 * served view shows the mutation (2). GREEN after the direction fix + the lazy capture
 * (the capture at the setter/collection-getter precedes the field write, so
 * prevSnapshot holds the true pre-mutation content).</p>
 */
@DisplayName("READSNAP: пин байпаса — rollback возвращает каноникал к до-транзакционному содержимому")
public class XdStorageReadsnapBypassPinTest {

    @TempDir
    Path folder;

    private static XdGalaxy galaxy() {
        final XdGalaxy g = new XdGalaxy();
        g.setId(UUID.randomUUID().toString());
        return g;
    }

    private void stagedBypassMutation_TheHeldWrapperMustSeeTheRestore(final boolean viaSetter) throws Exception {
        final Path db = folder.resolve("db-" + (viaSetter ? "s" : "c") + "-" + System.nanoTime());
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("rs-pin-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            XdUniverse universe = new XdUniverse();
            universe.setId("u1");
            universe.addGalaxy(galaxy());
            storage.save(universe, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }

        // reopen — the records materialize cold (the read-time capture ran, eager tree)
        IXdFileStorage session = XdStorageProvider.newOrGetFileStorage("rs-pin2-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx1 = session.beginTransaction(60_000L);
            final XdUniverse loaded = (XdUniverse) session.load(XdUniverse.class, "u1", tx1);
            assertNotNull(loaded);
            assertEquals(1, loaded.getGalaxies().size(), "the fixture state");

            if (viaSetter) {
                // the SETTER channel: the wrapper write-through mutates the CANONICAL
                final List<XdGalaxy> bigger = new ArrayList<>(loaded.getGalaxies());
                bigger.add(galaxy());
                loaded.setGalaxies(bigger);
            } else {
                // the COLLECTION-GETTER channel: getGalaxies() returns the canonical's live
                // list — the bypass mutation no setter ever sees
                loaded.getGalaxies().add(galaxy());
            }
            assertEquals(2, loaded.getGalaxies().size(), "the mutation landed on the canonical");
            session.update(loaded, tx1);   // stage (the mark fires here)
            tx1.rollback();                // the content restore: fillObject(canonical, prevSnapshot)

            // THE SAME-SESSION SERVED VIEW: a new transaction's load serves the record's
            // canonical as restored. (A fresh-session reload re-materializes from the
            // committed files and MASKS the corruption; the pre-update held wrapper
            // detaches from the record at the stage — neither is the instrument.)
            final IXdStorageTransaction tx2 = session.beginTransaction(60_000L);
            final XdUniverse served = (XdUniverse) session.load(XdUniverse.class, "u1", tx2);
            assertNotNull(served);
            assertEquals(1, served.getGalaxies().size(),
                    "the rollback must restore the record's canonical to the pre-transaction content"
                            + " (the same-session serving shows the truth)");
            session.commitTransaction(tx2);
        } finally {
            session.shutdown();
        }
    }

    @Test
    @DisplayName("ПИН A: сеттер-канал (setGalaxies) — rollback возвращает каноникал (held-wrapper)")
    public void setterChannel_RollbackRestoresTheCanonical() throws Exception {
        stagedBypassMutation_TheHeldWrapperMustSeeTheRestore(true);
    }

    @Test
    @DisplayName("ПИН B: коллекционный байпас (getGalaxies().add) — rollback возвращает каноникал")
    public void collectionGetterChannel_RollbackRestoresTheCanonical() throws Exception {
        stagedBypassMutation_TheHeldWrapperMustSeeTheRestore(false);
    }
}
