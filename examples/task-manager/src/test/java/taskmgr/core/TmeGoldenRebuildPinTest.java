package taskmgr.core;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.resource.XdStorageIsolationLevel;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import taskmgr.GoldenFolders;
import taskmgr.model.Task;
import taskmgr.model.TaskStatus;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Пины фазы 3 ТМЕ10–12 (docs/tasks/2.3.0/08): misordered enum-дерево golden-папки
 * маршрутизируется в 62-rebuild-from-data при ПЕРВОМ find через индекс — папка лечится
 * in-place, ids и timestamps нетронуты. Красные до маршрутизации: движок без неё отвечал
 * EQUALS(OPEN) = 3 из 5 (209, 220 не возвращались — число 07/08) и отказывал записи 142
 * DONE-записей.
 *
 * <p>Числа golden-формы: 147 записей = 142 DONE + 5 OPEN (209, 220, 301, 302, 304).
 * Golden-папка открывается на КОПИИ (GoldenFolders.copy) — стенд не трогается.</p>
 */
class TmeGoldenRebuildPinTest {

    private static final List<Long> GOLDEN_OPEN_IDS = List.of(209L, 220L, 301L, 302L, 304L);

    private record Session(IXdFileStorage storage, Path folder) implements AutoCloseable {

        static Session open(final Path folder) {
            return new Session(XdStorageProvider.newOrGetFileStorage("tme-rebuild-pin-" +
                    System.nanoTime(), folder.toString(), XdStorageConfig.builder()
                    .isolationLevel(XdStorageIsolationLevel.SNAPSHOT).build()), folder);
        }

        Collection<Task> findByStatus(final TaskStatus status) throws Exception {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                return storage.load(Task.class, "by_status", new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.EQUALS, status.name()), null), tx);
            } finally {
                storage.rollbackTransaction(tx);
            }
        }

        Collection<Task> allByIndex() throws Exception {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                final Set<Task> all = new HashSet<>();
                for (final TaskStatus status : TaskStatus.values()) {
                    all.addAll(findByStatus(status));
                }
                return all;
            } finally {
                storage.rollbackTransaction(tx);
            }
        }

        Collection<Task> brute() throws Exception {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                return storage.load(Task.class, tx);
            } finally {
                storage.rollbackTransaction(tx);
            }
        }

        Task load(final long id) throws Exception {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                final Task probe = new Task();
                probe.setId(id);
                storage.load(probe, tx);
                return probe;
            } finally {
                storage.rollbackTransaction(tx);
            }
        }

        public void close() {
            storage.shutdown();
        }
    }

    private static Session goldenCopy() throws Exception {
        return Session.open(GoldenFolders.copy("tme9-golden",
                Files.createTempDirectory("tme-rebuild-pin").resolve("golden")));
    }

    @Test
    @DisplayName("первый find EQUALS(OPEN) отвечает ВСЕМИ 5 (209 и 220 включительно), DONE = 142")
    void theFirstFindAnswersEveryRecordOfTheStatus() throws Exception {
        try (Session session = goldenCopy()) {
            final Collection<Task> open = session.findByStatus(TaskStatus.OPEN);
            assertEquals(5, open.size(), "the healed index serves EVERY OPEN record — the pre-routing "
                    + "engine answered 3 of 5 (209 and 220 were not returned; docs/tasks/2.3.0/08)");
            final Set<Long> openIds = new HashSet<>();
            for (final Task task : open) {
                openIds.add(task.getId());
            }
            assertEquals(Set.copyOf(GOLDEN_OPEN_IDS), openIds, "209 and 220 are back");
            assertEquals(142, session.findByStatus(TaskStatus.DONE).size(),
                    "the healed index serves every DONE record (the pre-routing engine answered 0)");
        }
    }

    @Test
    @DisplayName("паритет 71: union of EQUALS == IN-ответ == brute-скан; ids совпадают")
    void theParityHoldsOnTheHealedForm() throws Exception {
        try (Session session = goldenCopy()) {
            final Collection<Task> byIndex = session.allByIndex();
            final Collection<Task> brute = session.brute();
            assertEquals(brute.size(), byIndex.size(),
                    "the union of the single-status answers == the record count (the 71 parity)");
            final Set<Long> indexIds = new HashSet<>();
            for (final Task task : byIndex) {
                indexIds.add(task.getId());
            }
            for (final Task task : brute) {
                assertTrue(indexIds.contains(task.getId()),
                        "the index answers the record " + task.getId() + " the brute scan holds");
            }
        }
    }

    @Test
    @DisplayName("лечение долговечно: reopen — EQUALS(OPEN) = 5, EQUALS(DONE) = 142 снова")
    void theHealIsDurableAcrossReopen() throws Exception {
        final Path folder = GoldenFolders.copy("tme9-golden",
                Files.createTempDirectory("tme-rebuild-pin").resolve("golden"));
        try (Session session = Session.open(folder)) {
            assertEquals(5, session.findByStatus(TaskStatus.OPEN).size(), "the first find heals");
        }
        try (Session reopened = Session.open(folder)) {
            assertEquals(5, reopened.findByStatus(TaskStatus.OPEN).size(),
                    "the rebuilt tree survives the reopen (the durable staging)");
            assertEquals(142, reopened.findByStatus(TaskStatus.DONE).size());
        }
    }

    @Test
    @DisplayName("ids и timestamps СОХРАНЕНЫ лечением (запись до/после)")
    void theRebuildKeepsTheIdsAndTimestamps() throws Exception {
        final Path folder = GoldenFolders.copy("tme9-golden",
                Files.createTempDirectory("tme-rebuild-pin").resolve("golden"));
        java.time.LocalDateTime createdAtBefore;
        try (Session session = Session.open(folder)) {
            final Task zombie = session.load(209L);
            assertEquals(209L, zombie.getId());
            assertEquals(TaskStatus.OPEN, zombie.getStatus());
            createdAtBefore = zombie.getCreatedAt();
        }
        try (Session session = Session.open(folder)) {
            assertEquals(5, session.findByStatus(TaskStatus.OPEN).size(), "the rebuild fires");
            final Task after = session.load(209L);
            assertEquals(209L, after.getId(), "the id survives the rebuild");
            assertEquals(createdAtBefore, after.getCreatedAt(),
                    "the timestamp survives the rebuild (the records are not rewritten — only the "
                            + "index trees are)");
        }
    }

    @Test
    @DisplayName("после лечения записи разблокированы: 209 переводится в DONE и попадает в ответ")
    void theWritesAreUnlockedAfterTheHeal() throws Exception {
        try (Session session = goldenCopy()) {
            assertEquals(5, session.findByStatus(TaskStatus.OPEN).size(), "the first find heals");
            final IXdStorageTransaction tx = session.storage().beginTransaction(60_000L);
            try {
                final Task zombie = session.load(209L);
                zombie.setStatus(TaskStatus.DONE);
                session.storage().update(zombie, tx);
                session.storage().commitTransaction(tx);
            } catch (final Exception refused) {
                session.storage().rollbackTransaction(tx);
                throw new AssertionError("the write to the healed record is refused: "
                        + refused.getMessage(), refused);
            }
            assertEquals(142 + 1, session.findByStatus(TaskStatus.DONE).size(),
                    "the moved record is returned by the single-status search — the zombie is gone");
            assertEquals(4, session.findByStatus(TaskStatus.OPEN).size());
        }
    }
}
