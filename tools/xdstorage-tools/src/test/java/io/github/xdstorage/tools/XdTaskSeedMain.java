package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.entities.LinkKind;
import io.github.xdstorage.entities.TaskEntry;
import io.github.xdstorage.entities.TaskLink;
import io.github.xdstorage.entities.TaskStatus;
import io.github.xdstorage.entities.TargetKind;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;

/**
 * THE SCHEMA SEED for the task graph (the declare-on-first-save contract):
 * saves ONE probe record per class so MODEL.yaml declares TaskEntry and
 * TaskLink; the probes are deleted through the gated /write right after.
 * Runs BETWEEN the sidecar generations — the exclusive seat allows one
 * writer, and the seeder is that writer for its five seconds.
 *
 * <p>Run: java -cp &lt;the tools test classpath&gt; XdTaskSeedMain /tmp/agent-memory</p>
 */
public final class XdTaskSeedMain {

    private XdTaskSeedMain() {
    }

    public static void main(final String[] args) throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "task-seed-" + System.nanoTime(), args[0], 128, FilesFormat.YAML);
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final TaskEntry probe = new TaskEntry();
        probe.setSlug("seed-probe");
        probe.setTrain("seed");
        probe.setTitle("the schema seed probe");
        probe.setBody("declares TaskEntry; deleted right after");
        probe.setStatus(TaskStatus.OPEN);
        probe.setStatusNote("the seed");
        probe.setAuthor("zcode-main");
        storage.save(probe, tx);
        final TaskLink edge = new TaskLink();
        edge.setFromSlug("seed-probe");
        edge.setToSlug("seed-probe");
        edge.setToKind(TargetKind.TASK);
        edge.setKind(LinkKind.RELATES_TO);
        edge.setAuthor("zcode-main");
        storage.save(edge, tx);
        storage.commitTransaction(tx);
        storage.shutdown();
        System.out.println("seeded: TaskEntry + TaskLink declared");
    }
}
