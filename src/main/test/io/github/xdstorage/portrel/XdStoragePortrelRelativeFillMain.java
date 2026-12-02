package io.github.xdstorage.portrel;

import io.github.xdstorage.BinFeasEntity;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;

/**
 * PORTREL pin B helper (docs/tasks/2.2.0/52): fills a storage opened with the RELATIVE
 * folder spelling {@code ./pinb-db} from a child process whose working directory is the
 * test's temp dir. The recorded id-index values then carry the CWD-anchored spelling
 * {@code ./pinb-db/data/...}; the parent test (a DIFFERENT working directory) reopens the
 * same folder by its absolute path and must still resolve every record (the tail-cut
 * re-anchor). Test-source main — spawned only by XdStorageRecordedPathsContractTest.
 */
public final class XdStoragePortrelRelativeFillMain {

    private XdStoragePortrelRelativeFillMain() {
    }

    public static void main(final String[] args) {
        try {
            final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                    "portrel-pinb-" + System.nanoTime(), "./pinb-db", 128, FilesFormat.YAML);
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final BinFeasEntity entity = new BinFeasEntity("b1", 2);
            entity.setName("pinb-fill");
            storage.save(entity, tx);
            storage.commitTransaction(tx);
            storage.shutdown();
        } catch (final Throwable failure) {
            failure.printStackTrace();
            Runtime.getRuntime().halt(1);
        }
    }
}
