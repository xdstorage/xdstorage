package io.github.xdstorage.loadsuite;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStorageProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * THE DETERMINISTIC F4 REPRO (docs/tasks/2.4.0/02): the churn stress shape, collapsed
 * to one thread pair — a SNAPSHOT reader holding the parent while a foreign commit
 * runs the legal replace cycle (detach + delete), then the by-id load of the listed
 * child must serve the reader's version (the delete scar), never null.
 */
@DisplayName("F4 deterministic: the reader's by-id load survives the foreign delete")
public class XdStorageF4DeterministicProbeTest {

    @TempDir
    Path tmp;

    @Test
    @DisplayName("begin → foreign replace-commit → the listed child still loads in the reader's tx")
    public void readerKeepsTheListedChild() throws Exception {
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "f4-probe-" + System.nanoTime(), tmp.resolve("db").toString(),
                XdStorageConfigHolder.CONFIG);
        try {
            // seed: the parent with one child, one commit
            final String[] ids = new String[2];
            s.beginTransaction(60_000L);
            IXdStorageTransaction tx = s.getTransactionManager().getCurrentTransaction();
            final FkChurnParent parent = new FkChurnParent();
            parent.setId("p-probe");
            final FkChurnChild child = new FkChurnChild();
            child.setId("c-probe");
            child.setParent(parent);
            parent.getChildren().add(child);
            s.save(parent, tx);
            s.commitTransaction(tx);
            ids[0] = parent.getId();
            ids[1] = child.getId();

            // the reader's snapshot: the parent loaded (the children lazy-filled inside the tx)
            final IXdStorageTransaction readerTx = s.beginTransaction(60_000L);
            final FkChurnParent held = s.load(FkChurnParent.class, ids[0], readerTx);
            final java.util.Collection<FkChurnChild> heldChildren = held.getChildren();
            System.out.println("[probe] held children: " + heldChildren.size());

            // the foreign replace cycle: detach + delete, one commit
            s.beginTransaction(60_000L);
            tx = s.getTransactionManager().getCurrentTransaction();
            final FkChurnParent fresh = s.load(FkChurnParent.class, ids[0], tx);
            final FkChurnChild freshChild = fresh.getChildren().iterator().next();
            fresh.getChildren().remove(freshChild);
            s.update(fresh, tx);
            s.delete(freshChild, tx);
            s.commitTransaction(tx);
            System.out.println("[probe] the replace commit landed");

            // THE READER'S BY-ID LOAD: the delete scar must answer with the reader's version
            final FkChurnChild reloaded = s.load(FkChurnChild.class, ids[1], readerTx);
            System.out.println("[probe] reloaded in the reader's tx = " + reloaded);
            assertNotNull(reloaded, "the listed child must load in the reader's transaction "
                    + "(the delete scar serves the snapshot version)");
            s.rollbackTransaction(readerTx);
        } finally {
            s.shutdown();
        }
    }

    /** The config holder keeps the checkstyle import order calm. */
    private static final class XdStorageConfigHolder {
        static final io.github.xdstorage.XdStorageConfig CONFIG =
                io.github.xdstorage.XdStorageConfig.builder().build();
    }
}
