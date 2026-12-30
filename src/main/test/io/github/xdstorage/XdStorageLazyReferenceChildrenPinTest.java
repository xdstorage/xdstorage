package io.github.xdstorage;

import io.github.xdstorage.autosave.LazyRefChild;
import io.github.xdstorage.autosave.LazyRefParent;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE LAZY-REFERENCE CHILDREN PIN (the owner's ask 2026-12-31): the parent
 * loaded with its children as the LAZY references, the children left
 * un-materialized, the parent's own write — the children must NOT be touched
 * (not updated, not saved): «родительский write должен заглушке только
 * линковку» (the MASSFILL-fix contract in the cascade engine). The regression
 * this pins: a worker's one-level universe update cascade-upserted the seed
 * systems as the NULL stubs, wiping their durable collections.
 *
 * THE DECLARATIVE FINDING (the dig 2026-12-31): the stub getters do NOT
 * materialize by default — the lazy load = the MODEL's opt-in via
 * {@code @XdStorageLoadByGetMethod} on the field (the generated wrapper emits
 * the load-by-get accessor only for the annotated fields; the un-annotated
 * getter = the plain delegation onto the not-yet-loaded stub = the null).
 * The second test pins the annotated shape: the by-id child read materializes.
 *
 * The scenario: the phase 1 seeds the parent with the materialized children;
 * the phase 2 reopens the base (the fresh instance = the lazy state), loads
 * the parent, mutates ONLY the parent's own scalar, saves; the phase 2.5
 * verifies THE CONTRACT — the children's DURABLE records byte-equal the
 * originals (the direct loads bypassing the lazy collection). The phase 3
 * reads through the parent's lazy collection as the DIAGNOSTIC ONLY: the
 * stubs' getters returning null after the parent's write = the SEPARATE
 * materialization seam (observed 2026-12-31, the durable records intact —
 * not this pin's contract).
 */
@DisplayName("the lazy-reference children: the parent's write leaves the stubs untouched")
public class XdStorageLazyReferenceChildrenPinTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("the parent's own-scalar write over the lazy children leaves their durable bodies untouched")
    public void theLazyChildrenStayUntouched() throws Exception {
        final Path folder = temp.resolve("lazy-pin");
        final String originalOne = "ORIGINAL body one — the durable text";
        final String originalTwo = "ORIGINAL body two — the durable text";
        final String mutatedTitle = "THE MUTATED TITLE (the parent's own scalar)";

        // PHASE 1: the materialized seed
        IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "lazy-pin-1", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final LazyRefParent parent = new LazyRefParent();
            parent.setTitle("the original title");
            for (final String body : new String[]{originalOne, originalTwo}) {
                final LazyRefChild child = new LazyRefChild();
                child.setBody(body);
                parent.getChildren().add(child);
            }
            s.save(parent, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }

        // PHASE 2: the fresh open, the parent loaded (the children = the lazy
        // state), ONLY the parent's scalar mutated, the write — the children's
        // getters NEVER called (no materialization)
        s = XdStorageProvider.newOrGetFileStorage(
                "lazy-pin-2", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final LazyRefParent loaded = s.load(LazyRefParent.class, tx).iterator().next();
            loaded.setTitle(mutatedTitle);
            s.update(loaded, tx);
            s.commitTransaction(tx);
        } finally {
            s.shutdown();
        }

        // PHASE 2.5 — THE DIAGNOSTIC FORK: the DIRECT child loads (bypassing the
        // parent's lazy collection) tell WHERE the bodies stand: the store intact
        // (the originals) = the phase-3 nulls were the lazy-stub reads; the nulls
        // here = the write truly wiped the durable records (the engine bug)
        s = XdStorageProvider.newOrGetFileStorage(
                "lazy-pin-2b", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction dtx = s.beginTransaction(60_000L);
            final List<String> directBodies = new ArrayList<>();
            for (final LazyRefChild child : s.load(LazyRefChild.class, dtx)) {
                directBodies.add(child.getBody());
            }
            s.rollbackTransaction(dtx);
            System.out.println("[DIAG] the direct child bodies after the parent write: "
                    + directBodies);
            assertTrue(directBodies.contains(originalOne) && directBodies.contains(originalTwo),
                    "THE DIRECT STORE CHECK: the parent write wiped the children's durable"
                            + " bodies — the stub-skip contract broken: " + directBodies);
        } finally {
            s.shutdown();
        }

        // PHASE 3: THE DIAGNOSTIC ONLY (not asserted): the stubs' getters after
        // the parent's write return null (the materialization seam — the separate
        // topic; the DURABLE records = verified intact in the phase 2.5)
        s = XdStorageProvider.newOrGetFileStorage(
                "lazy-pin-3", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final LazyRefParent reloaded = s.load(LazyRefParent.class, tx).iterator().next();
            assertEquals(mutatedTitle, reloaded.getTitle(), "the parent's mutation landed");
            assertEquals(2, reloaded.getChildren().size(), "the children count intact");
            final Object first = reloaded.getChildren().get(0);
            System.out.println("[DIAG-P3] class=" + first.getClass().getName()
                    + " isReference=" + io.github.xdstorage.utils.XdStorageObjectUtils
                            .isReference(first)
                    + " body=" + ((LazyRefChild) first).getBody());
            System.out.println("[DIAG-P3] second getBody: "
                    + ((LazyRefChild) first).getBody());
            s.rollbackTransaction(tx);
        } finally {
            s.shutdown();
        }
    }

    @Test
    @DisplayName("the LoadByGetMethod child materializes on the by-id read; the durable body survives the parent write")
    public void theLoadByGetChildMaterializes() throws Exception {
        final Path folder = temp.resolve("lbg");
        IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "lbg-1", folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final LazyRefParent parent = new LazyRefParent();
            parent.setTitle("the lbg parent");
            final LazyRefChild child = new LazyRefChild();
            child.setBody("THE ANNOTATED BODY");
            parent.getChildren().add(child);
            s.save(parent, tx);
            s.commitTransaction(tx);
            final Long parentId = parent.getId();
            final Long childId = child.getId();
            // THE PARENT WRITE with the child left as the stub
            final IXdStorageTransaction rtx = s.beginTransaction(60_000L);
            final LazyRefParent reloaded = s.load(LazyRefParent.class, parentId, rtx);
            reloaded.setTitle("the mutated");
            s.update(reloaded, rtx);
            s.commitTransaction(rtx);
            // THE BY-ID READ: the annotated getter materializes the durable body
            final IXdStorageTransaction ctx = s.beginTransaction(60_000L);
            final LazyRefChild loaded = s.load(LazyRefChild.class, childId, ctx);
            assertEquals("THE ANNOTATED BODY", loaded.getBody(),
                    "the LoadByGetMethod child materializes on the by-id read");
            s.rollbackTransaction(ctx);
        } finally {
            s.shutdown();
        }
    }
}
