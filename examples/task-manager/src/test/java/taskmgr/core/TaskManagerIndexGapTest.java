package taskmgr.core;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.exceptions.XdStorageException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import taskmgr.GoldenFolders;
import taskmgr.model.Task;
import taskmgr.model.TaskStatus;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A write the storage refuses because its index does not reach the record (docs/tasks/2.3.0/07).
 * The refusal is recognized by its shape, the write is tried once more on a reopened storage, and
 * what comes out names the record and the way out. The retry is witnessed by how many times the
 * storage was reopened — one per failed attempt — never by the message alone.
 * <p>
 * The zombie folder is the golden one ({@code tme9-golden-README.md}): an enum index written
 * before the engine's fix, refused by the engine in its own words. The shape a reopen heals is
 * made with a storage dressed to refuse the first write the way the engine does.
 */
class TaskManagerIndexGapTest {

    @TempDir
    Path temp;

    private Path golden;

    @BeforeEach
    void unpackTheGoldenFolder() throws IOException {
        golden = temp.resolve("golden");
        GoldenFolders.copy("tme9-golden", golden);
    }

    /**
     * A storage that refuses the first write it is given with the given sentence, then behaves.
     */
    private static IXdFileStorage refusingFirstWrite(final IXdFileStorage real, final AtomicInteger refusals,
                                                     final String sentence) {
        return (IXdFileStorage) Proxy.newProxyInstance(IXdFileStorage.class.getClassLoader(),
                new Class<?>[] {IXdFileStorage.class}, (proxy, method, args) -> {
                    final String name = method.getName();
                    if ((name.equals("update") || name.equals("delete") || name.equals("save"))
                            && refusals.getAndIncrement() == 0) {
                        throw new XdStorageException(sentence);
                    }
                    try {
                        return method.invoke(real, args);
                    } catch (final InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    @Test
    void aZombieIsTriedAgainOnAReopenedStorageAndThenNamed() {
        try (TaskManager tm = TaskManager.open(golden)) {
            assertEquals(0, tm.reopenings());

            final AppException.IndexGap gap = assertThrows(AppException.IndexGap.class,
                    () -> tm.updateTask(209L, new TaskInput().setPriority(2)));

            assertEquals(AppException.Code.INDEX_GAP, gap.code());
            assertEquals(4, gap.exitCode());
            assertEquals("Task-by_status", gap.index());
            assertEquals(List.of(209L), gap.unreachable());
            assertTrue(gap.retried());
            assertTrue(gap.getMessage().contains("Run `task-manager recipe`"), gap.getMessage());
            assertTrue(gap.getCause() instanceof XdStorageException, "the storage's refusal is kept: " + gap);
            // two failed attempts, one reopening after each — the retry happened
            assertEquals(2, tm.reopenings());
            // the storage reopened serves again, and the record is as it was
            assertEquals(3, tm.task(209L).getPriority());
            assertEquals(TaskStatus.OPEN, tm.task(209L).getStatus());
        }
    }

    @Test
    void aRefusalThatAReopenHealsIsRetriedAndTheChangeLands() {
        final Path folder = temp.resolve("heals");
        final long id;
        try (TaskManager tm = TaskManager.open(folder)) {
            id = tm.createTask(new TaskInput().setTitle("a")).getId();
        }
        final AtomicInteger refusals = new AtomicInteger();
        try (TaskManager tm = TaskManager.open(folder, storage -> refusingFirstWrite(storage, refusals,
                "object of Task-by_status with id " + id + " does not exists"))) {
            final Task task = tm.updateTask(id, new TaskInput().setTitle("b"));

            assertEquals("b", task.getTitle());
            assertEquals(1, refusals.get(), "the storage refused once");
            assertEquals(1, tm.reopenings(), "and was reopened once, for the retry");
        }
        try (TaskManager tm = TaskManager.open(folder)) {
            assertEquals("b", tm.task(id).getTitle(), "the retried write is what is on disk");
            assertEquals(0, tm.reopenings());
        }
    }

    @Test
    void anyOtherStorageFailureIsNotRetried() {
        final Path folder = temp.resolve("other");
        final long id;
        try (TaskManager tm = TaskManager.open(folder)) {
            id = tm.createTask(new TaskInput().setTitle("a")).getId();
        }
        final AtomicInteger refusals = new AtomicInteger();
        try (TaskManager tm = TaskManager.open(folder, storage -> refusingFirstWrite(storage, refusals,
                "the disk is full"))) {
            final AppException.Storage failure = assertThrows(AppException.Storage.class,
                    () -> tm.updateTask(id, new TaskInput().setTitle("b")));

            assertEquals(AppException.Code.STORAGE, failure.code());
            assertEquals(1, refusals.get(), "not this failure: no retry");
            assertEquals(1, tm.reopenings(), "one failed attempt, one reopening");
            assertEquals("a", tm.task(id).getTitle());
        }
    }

    @Test
    void theRefusalIsRecognizedByItsShape() {
        assertEquals("Task-by_status", IndexRefusal.tree(
                new XdStorageException("object of Task-by_status with id 209 does not exists")));
        assertEquals("Project-1", IndexRefusal.tree(
                new XdStorageException("object of Project-1 with key 5 and value 7 does not exists")));
        assertEquals("Project-1", IndexRefusal.tree(
                new XdStorageException("object with key 5 and value 7 does not exists in Project-1")));
        // the engine's second sentence for the same family — the second record of one transaction
        assertEquals("", IndexRefusal.tree(new XdStorageException(
                "search index couldn't be updated because object with id 209 doesn't exist")));
        assertTrue(IndexRefusal.is(new XdStorageException(
                "search index couldn't be updated because object with id 209 doesn't exist")));
        // the engine's grammar may be fixed one day
        assertEquals("", IndexRefusal.tree(new XdStorageException(
                "search index could not be updated because object with id 209 does not exist")));
        assertEquals("Task-by_status", IndexRefusal.tree(
                new XdStorageException("object of Task-by_status with id 209 does not exist")));
        // and the refusal may travel inside another failure
        assertEquals("Task-by_status", IndexRefusal.tree(new IllegalStateException(
                new XdStorageException("object of Task-by_status with id 1 does not exists"))));
        assertEquals("", IndexRefusal.tree(new XdStorageException("object with id 5 does not exists")));

        assertNull(IndexRefusal.tree(new XdStorageException("object of Task-by_status with id 209 is exists")));
        assertNull(IndexRefusal.tree(new XdStorageException("Not all foreign keys are deleted")));
        assertNull(IndexRefusal.tree(new RuntimeException()));
        assertNull(IndexRefusal.tree(new RuntimeException((String) null)));
    }
}
