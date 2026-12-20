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
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A2.3 MIXED-KEY (the FK estate gap closure): the parent with the STRING
 * (UUID-shaped) id + the children with the auto-LONG ids through the
 * AutoSave/FK cascade. The FK estate used the same-typed ids everywhere —
 * this pin proves the mixed shape behaves IDENTICALLY to the same-key:
 * (a) the cascade save + the reload by the string id; (b) THE TWO-STEP CHILD
 * REMOVAL (the collection removal + the parent update dissolves the FK pair
 * → the orphan record = the app's explicit delete); (c) THE DIRECT DELETE OF
 * A STILL-REFERENCED CHILD = THE DETERMINISTIC VETO (70 FKDEL FIXED: the
 * uniform early refusal at the engine's delete branch — 3/3 runs verified).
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
            // (a) THE CASCADE SAVE: the string-id parent + two auto-long children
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

            final IXdStorageTransaction rtx = s.beginTransaction(60_000L);
            final MixedKeyParent loaded = s.load(MixedKeyParent.class, parent.getUuid(), rtx);
            assertNotNull(loaded, "the parent reloads by the string id");
            assertEquals(2, loaded.getChildren().size(), "the cascade children hydrated");
            rtx.commit();

            // (b) THE TWO-STEP CHILD REMOVAL: the collection removal + the parent
            // update dissolves the FK pair → the orphan record = the app's explicit
            // delete (now legal: no live pair vetoes it)
            final IXdStorageTransaction utx = s.beginTransaction(60_000L);
            final MixedKeyParent owned = s.load(MixedKeyParent.class, parent.getUuid(), utx);
            final MixedKeyChild removed = owned.getChildren().get(0);
            final Long removedId = removed.getId();
            owned.getChildren().remove(0);
            s.update(owned, utx);
            utx.commit();

            final IXdStorageTransaction vtx = s.beginTransaction(60_000L);
            final MixedKeyParent after = s.load(MixedKeyParent.class, parent.getUuid(), vtx);
            assertEquals(1, after.getChildren().size(), "one child remains");
            assertNotNull(s.load(MixedKeyChild.class, removedId, vtx),
                    "the orphan record survives until the app deletes it");
            vtx.commit();

            final IXdStorageTransaction otx = s.beginTransaction(60_000L);
            final MixedKeyChild orphan = s.load(MixedKeyChild.class, removedId, otx);
            s.delete(orphan, otx);
            otx.commit();

            final IXdStorageTransaction gtx = s.beginTransaction(60_000L);
            assertNull(s.load(MixedKeyChild.class, removedId, gtx), "the orphan deleted");
            gtx.commit();

            // (c) THE DIRECT DELETE OF A STILL-REFERENCED CHILD = THE VETO AT THE
            // COMMIT (70 FKDEL FIXED: the parent-delete waiter arms deterministically
            // at the child delete — the commit vetoes unless the parent deletes too;
            // the integrity-first canon of the pinned DeleteChildAlone test)
            final IXdStorageTransaction dtx = s.beginTransaction(60_000L);
            final MixedKeyParent refetched = s.load(MixedKeyParent.class, parent.getUuid(), dtx);
            final MixedKeyChild remaining = s.load(MixedKeyChild.class,
                    refetched.getChildren().get(0).getId(), dtx);
            assertNotNull(remaining);
            s.delete(remaining, dtx);
            assertThrows(Exception.class, () -> dtx.commit(),
                    "the orphan veto at the commit (the referenced child kept)");
            dtx.rollback();

            final IXdStorageTransaction ktx = s.beginTransaction(60_000L);
            assertNotNull(s.load(MixedKeyChild.class,
                    refetched.getChildren().get(0).getId(), ktx), "the veto kept the child");
            ktx.commit();
        } finally {
            s.shutdown();
        }
    }
}
