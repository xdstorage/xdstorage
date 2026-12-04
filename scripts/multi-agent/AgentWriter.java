/** MULTIAGENT (docs/tasks/2.2.0/59): the scenario's WRITER — opens the folder, commits
 * rounds on a timer for the given seconds, prints READY after the first commit, closes
 * cleanly. The hold window is when the inspectors and the second writer probe. */
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;

public final class AgentWriter {

    public static void main(final String[] args) throws Exception {
        final String folder = args[0];
        final int seconds = Integer.parseInt(args[1]);
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "agent-writer-" + System.nanoTime(), folder, 128, FilesFormat.YAML);
        final long deadline = System.currentTimeMillis() + seconds * 1000L;
        int committed = 0;
        boolean readyPrinted = false;
        while (System.currentTimeMillis() < deadline) {
            final IXdStorageTransaction tx = s.beginTransaction(30_000L);
            for (int i = 0; i < 5; i++) {
                final AgentNote note = new AgentNote();
                note.setId("note-" + committed);
                note.setPayload("the writer's memory entry " + committed);
                s.save(note, tx);
                committed++;
            }
            s.commitTransaction(tx);
            if (!readyPrinted) {
                System.out.println("READY committed=" + committed);
                readyPrinted = true;
            }
            Thread.sleep(500L);
        }
        s.shutdown();
        System.out.println("WRITER-DONE committed=" + committed);
    }
}
