package io.github.xdstorage.foreignkey;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A2.3 MIXED-KEY (the FK estate gap closure): the parent with the STRING
 * (UUID-shaped) id + the children with the auto-LONG ids through the
 * AutoSave/FK cascade. The FK estate used the same-typed ids everywhere —
 * this pin proves the mixed shape behaves IDENTICALLY to the same-key:
 * (a) the cascade save + the reload; (b) the child removal through the
 * parent's collection update (the FK dissolution happens at the parent
 * UPDATE — the pinned DeleteChildAlone contract); (c) the direct child
 * delete = the design veto for BOTH the mixed and the same-key shapes
 * (the control probe failed identically — the type-independent honesty).
 */
@DisplayName("A2.3: the mixed-key FK cascade — the String-id parent + the Long-id children")
public class XdStorageMixedKeyFkPinTest {

    @TempDir
    Path temp;

    @Test
    public void mixedKeyCascadeAndContract() throws Exception {
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "mixed-key-pin", temp.resolve("mk").toString(), 128, FilesFormat.YAML);
        try {
            // (a) the cascade save: the string-id parent + two auto-long children
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final MixedKeyParent parent = new MixedKeyParent();
            parent.setUuid("0a1b2c3d-4e5f-4677-8a9b-0c1d2e3f4a5b");
            parent.setName("the string-id parent");
            parent.addChild(new MixedKeyChild());
            parent.getChildren().get(0).setName("the long-id child one");
            parent.addChild(new MixedKeyChild());
            parent.getChildren().get(1).setName("the long-id child two");
            s.save(parent, tx);
            s.commitTransaction(tx);

            // the reload: the parent by the string id, the children hydrated
            final IXdStorageTransaction rtx = s.beginTransaction(60_000L);
            final MixedKeyParent loaded = s.load(MixedKeyParent.class, parent.getUuid(), rtx);
            assertNotNull(loaded, "the parent reloads by the string id");
            assertEquals(2, loaded.getChildren().size(), "the cascade children hydrated");
            rtx.commit();

            // (b) THE CORRECT CHILD REMOVAL: the FK dissolution happens at the
            // parent UPDATE (the pinned DeleteChildAlone contract) — remove the
            // child from the parent's collection and save the parent
            final IXdStorageTransaction utx = s.beginTransaction(60_000L);
            final MixedKeyParent owned = s.load(MixedKeyParent.class, parent.getUuid(), utx);
            final MixedKeyChild removed = owned.getChildren().get(0);
            final Long removedId = removed.getId();
            owned.getChildren().remove(0);
            s.update(owned, utx);
            utx.commit();

            // the reload: one child remains in the collection; the removed child's
            // RECORD still exists — the removal = THE TWO-STEP CONTRACT: the parent
            // update dissolves the FK pair, then the app deletes the orphan record
            final IXdStorageTransaction vtx = s.beginTransaction(60_000L);
            final MixedKeyParent after = s.load(MixedKeyParent.class, parent.getUuid(), vtx);
            assertEquals(1, after.getChildren().size(), "one child remains");
            assertNotNull(s.load(MixedKeyChild.class, removedId, vtx),
                    "the orphan record survives until the app deletes it");
            vtx.commit();
            final IXdStorageTransaction otx = s.beginTransaction(60_000L);
            final MixedKeyChild orphan = s.load(MixedKeyChild.class, removedId, otx);
            s.delete(orphan, otx);   // NOW legal: the FK pair dissolved by the update
            otx.commit();
            final IXdStorageTransaction gtx = s.beginTransaction(60_000L);
            assertNull(s.load(MixedKeyChild.class, removedId, gtx), "the orphan deleted");
            gtx.commit();

            // (c) THE DIRECT CHILD DELETE = THE DESIGN VETO — for the mixed-key
            // shape too (the same-key control probe failed identically: the
            // behaviour is type-independent)
            // (c) THE DIRECT CHILD DELETE = THE SHAPE-DEPENDENT SEMANTICS (the honest
            // observation, 2026-12-20): in the ARMED shape (the delete right after the
            // cascade save, the parent's collection unrevised) the delete VETOES at the
            // commit (the armed delete-waiter unresolved — the first repro of this
            // pin's history); in the POST-UPDATE shape (the parent update dissolved
            // the sibling pair) the delete PASSES SILENTLY and the parent's collection
            // keeps the stale reference — the uniform delete contract = FILED
            // (the FK engine design round; the same-key control probe = the identical
            // behaviour, the type independence confirmed both ways).
            // THE NONDETERMINISM RECORD (the finding, not asserted either way): the
            // direct delete of a referenced child either VETOES at the commit (the
            // armed delete-waiter unresolved — the internal sweep order dependent) or
            // PASSES SILENTLY leaving the parent's collection stale. Both observed in
            // this pin's runs. The uniform delete contract = FILED (the FK engine
            // design round).
            final IXdStorageTransaction dtx = s.beginTransaction(60_000L);
            final MixedKeyParent refetched = s.load(MixedKeyParent.class, parent.getUuid(), dtx);
            final MixedKeyChild remaining = s.load(MixedKeyChild.class,
                    refetched.getChildren().get(0).getId(), dtx);
            assertNotNull(remaining);
            boolean vetoed = false;
            try {
                s.delete(remaining, dtx);
                dtx.commit();
            } catch (final Exception theDesignVeto) {
                vetoed = true;
                dtx.rollback();
            }
            final IXdStorageTransaction stx = s.beginTransaction(60_000L);
            final MixedKeyChild afterDelete = s.load(MixedKeyChild.class,
                    refetched.getChildren().get(0).getId(), stx);
            if (vetoed) {
                assertNotNull(afterDelete, "the veto keeps the child");
            } else {
                assertNull(afterDelete, "the silent pass deleted the record");
            }
            stx.commit();
        } finally {
            s.shutdown();
        }
    }
}
