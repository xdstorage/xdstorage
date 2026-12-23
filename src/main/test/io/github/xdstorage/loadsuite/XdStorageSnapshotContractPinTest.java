package io.github.xdstorage.loadsuite;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.resource.XdStorageIsolationLevel;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.XdStoragePolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * КОНТРАКТНЫЕ ПИНЫ УТВЕРЖДЁННЫХ РЕШЕНИЙ (2026-12-23, слова владельца в
 * docs/tasks/2.4.0/01 «РЕШЕНИЯ ВЛАДЕЛЬЦА»): три красных-до (решения, ждущие
 * имплементации мультиверсионного чтения — задачи 2.4.0/01+02) и один регрессионный
 * (обязанный быть зелёным и ДО и ПОСЛЕ фикса). Каждый пин = одно решение, дословно.
 *
 * <p>Пины disabled НЕ как «известно сломано», а как «контракт утверждён, имплементация
 * в поезде» — снимаются только вместе с зелёным прогоном (правило поезда: задача
 * закрывается зелёным детерминированным пином).</p>
 */
@DisplayName("Snapshot contract pins: the owner's approved decisions, one pin each")
public class XdStorageSnapshotContractPinTest {

    private static final long TX_TIMEOUT_MS = 20_000L;

    /** Три руки хранения — как во всём load-сьюте (политика × способ). */
    public enum Arm {
        CLASS_HASH, CLASS_BTREE, SINGLE
    }

    /** Доменный бин руки: counter + name (достаточно для контрактов). */
    public static class ContractBean {
        @XdStorageObjectId
        private String id;
        @XdStorageFullTextSearchField
        private String name;
        private long balance;

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public long getBalance() { return balance; }
        public void setBalance(long balance) { this.balance = balance; }
    }

    private static Class<?> beanOf(final Arm arm) {
        switch (arm) {
            case CLASS_HASH:
                return ContractBeanClassHash.class;
            case CLASS_BTREE:
                return ContractBeanClassBtree.class;
            default:
                return ContractBeanSingle.class;
        }
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class ContractBeanClassHash extends ContractBean {
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class ContractBeanClassBtree extends ContractBean {
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class ContractBeanSingle extends ContractBean {
    }

    private static IXdFileStorage open(final Arm arm, final Path dir, final String name) {
        final io.github.xdstorage.XdStorageConfig config = io.github.xdstorage.XdStorageConfig.builder()
                .isolationLevel(XdStorageIsolationLevel.SNAPSHOT)
                .defaultTransactionTimeoutMillis(TX_TIMEOUT_MS)
                .build();
        return XdStorageProvider.newOrGetFileStorage("contract-" + arm + "-" + name + "-"
                + java.util.UUID.randomUUID(), dir.resolve(arm.name()).toString(), config);
    }

    private static ContractBean bean(final Arm arm, final String id, final long balance) throws Exception {
        final ContractBean bean = (ContractBean) beanOf(arm).getDeclaredConstructor().newInstance();
        bean.setId(id);
        bean.setName("bean-" + id);
        bean.setBalance(balance);
        return bean;
    }

    private static ContractBean load(final IXdFileStorage s, final Arm arm, final String id,
                                     final IXdStorageTransaction tx) throws Exception {
        return (ContractBean) s.load(beanOf(arm), id, tx);
    }

    // ------------------------------------------------------------------ РЕШЕНИЕ 2

    @ParameterizedTest(name = "{0}")
    @EnumSource(Arm.class)
    @DisplayName("РЕШЕНИЕ «строгая семантика вставок»: запись, рождённая после начала "
            + "SNAPSHOT-читателя, для него НЕВИДИМА (by-id = null)")
    @org.junit.jupiter.api.Disabled("контракт утверждён 2026-12-23 (docs/tasks/2.4.0/01, "
            + "РЕШЕНИЕ 2), имплементация = задача 2.4.0/01 (сейчас вставка после начала "
            + "читателя ВИДИМА — поведение меняется решением)")
    public void bornAfterSnapshotIsInvisible(final Arm arm, @TempDir final Path dir) throws Exception {
        final IXdFileStorage s = open(arm, dir, "ins");
        try {
            // читатель открывает транзакцию ДО рождения записи
            final IXdStorageTransaction reader = s.beginTransaction(TX_TIMEOUT_MS);
            try {
                // чужой коммит создаёт запись
                s.beginTransaction(TX_TIMEOUT_MS);
                final IXdStorageTransaction writer = s.getTransactionManager().getCurrentTransaction();
                s.save(bean(arm, "born-later", 100L), writer);
                s.commitTransaction(writer);

                // контракт: в снимке читателя записи нет
                assertNull(load(s, arm, "born-later", reader),
                        "a record born after the reader's snapshot must be invisible to it");
            } finally {
                s.rollbackTransaction(reader);
            }
        } finally {
            s.shutdown();
        }
    }

    // ------------------------------------------------------------------ РЕШЕНИЕ 2 (FK-форма)

    @Test
    @DisplayName("РЕШЕНИЕ «строгая семантика вставок», FK-форма: родитель в снимке "
            + "читателя НЕ перечисляет ребёнка, рождённого после начала транзакции")
    @org.junit.jupiter.api.Disabled("контракт утверждён 2026-12-23 (РЕШЕНИЕ 2), "
            + "имплементация = задача 2.4.0/02 (сейчас ленивое заполнение коллекции "
            + "подтягивает вставленного после начала читателя ребёнка)")
    public void parentListExcludesPostSnapshotChild(@TempDir final Path dir) throws Exception {
        final IXdFileStorage s = XdStorageProvider.newOrGetFileStorage(
                "contract-fk-" + java.util.UUID.randomUUID(), dir.resolve("fk").toString(),
                io.github.xdstorage.XdStorageConfig.builder()
                        .isolationLevel(XdStorageIsolationLevel.SNAPSHOT)
                        .defaultTransactionTimeoutMillis(TX_TIMEOUT_MS).build());
        try {
            // seed: родитель с одним ребёнком
            s.beginTransaction(TX_TIMEOUT_MS);
            final IXdStorageTransaction seed = s.getTransactionManager().getCurrentTransaction();
            final FkChurnParent parent = new FkChurnParent();
            parent.setId("p-contract");
            final FkChurnChild kept = new FkChurnChild();
            kept.setId("c-kept");
            kept.setParent(parent);
            parent.getChildren().add(kept);
            s.save(parent, seed);
            s.commitTransaction(seed);

            // читатель открывает снимок и держит родителя
            final IXdStorageTransaction reader = s.beginTransaction(TX_TIMEOUT_MS);
            try {
                final FkChurnParent held = s.load(FkChurnParent.class, "p-contract", reader);
                assertNotNull(held);

                // чужой коммит ПРИВЯЗЫВАЕТ нового ребёнка (без удаления — чистая вставка)
                s.beginTransaction(TX_TIMEOUT_MS);
                final IXdStorageTransaction writer = s.getTransactionManager().getCurrentTransaction();
                final FkChurnParent fresh = s.load(FkChurnParent.class, "p-contract", writer);
                final FkChurnChild born = new FkChurnChild();
                born.setId("c-born");
                born.setParent(fresh);
                fresh.getChildren().add(born);
                s.update(fresh, writer);
                s.commitTransaction(writer);

                // контракт: в снимке читателя нового ребёнка нет
                boolean sawBorn = false;
                for (final FkChurnChild child : held.getChildren()) {
                    if (child != null && "c-born".equals(child.getId())) {
                        sawBorn = true;
                    }
                }
                assertTrue(!sawBorn, "a child born after the reader's snapshot must not appear "
                        + "in the parent's list within the reader's transaction");
            } finally {
                s.rollbackTransaction(reader);
            }
        } finally {
            s.shutdown();
        }
    }

    // ------------------------------------------------------------------ РЕШЕНИЕ 4

    @ParameterizedTest(name = "{0}")
    @EnumSource(Arm.class)
    @DisplayName("РЕШЕНИЕ «удержание/отказ»: читатель видит ЛИБО свою версию, ЛИБО "
            + "громкий отказ «перечитай» — никогда молчаливую чужую")
    @org.junit.jupiter.api.Disabled("контракт утверждён 2026-12-23 (РЕШЕНИЕ 3 «полка "
            + "активных» + граница громкого отказа), имплементация = задача 2.4.0/01 "
            + "(сейчас читатель получает молчаливую промежуточную версию — F1)")
    public void theReaderSeesItsVersionOrTheLoudRefusal(final Arm arm, @TempDir final Path dir) throws Exception {
        final IXdFileStorage s = open(arm, dir, "ret");
        try {
            // seed: счётчик = 0
            s.beginTransaction(TX_TIMEOUT_MS);
            final IXdStorageTransaction seed = s.getTransactionManager().getCurrentTransaction();
            s.save(bean(arm, "ctr", 0L), seed);
            s.commitTransaction(seed);

            // читатель открывает снимок (версия = 0)
            final IXdStorageTransaction reader = s.beginTransaction(TX_TIMEOUT_MS);
            try {
                // три чужих коммита: счётчик 0 → 1 → 2 → 3
                for (int i = 0; i < 3; i++) {
                    s.beginTransaction(TX_TIMEOUT_MS);
                    final IXdStorageTransaction writer = s.getTransactionManager().getCurrentTransaction();
                    final ContractBean fresh = load(s, arm, "ctr", writer);
                    fresh.setBalance(fresh.getBalance() + 1);
                    s.update(fresh, writer);
                    s.commitTransaction(writer);
                }

                // контракт: СВОЯ версия (0) ЛИБО XdStorageStaleSnapshotException; молчаливая
                // чужая (1/2/3) = дефект F1
                final AtomicReference<Exception> refused = new AtomicReference<>();
                Long seen = null;
                try {
                    seen = load(s, arm, "ctr", reader).getBalance();
                } catch (final io.github.xdstorage.exceptions.XdStorageStaleSnapshotException stale) {
                    refused.set(stale);
                }
                assertTrue(refused.get() != null || seen == 0L,
                        "the reader must see ITS version (0) or the loud re-read refusal; got "
                                + seen + " — a silent foreign version (the F1 defect)");
            } finally {
                s.rollbackTransaction(reader);
            }
        } finally {
            s.shutdown();
        }
    }

    // ------------------------------------------------------------------ РЕГРЕССИОННЫЙ

    @ParameterizedTest(name = "{0}")
    @EnumSource(Arm.class)
    @DisplayName("РЕГРЕССИОННЫЙ (зелёный и до, и после фикса): повторное чтение в одной "
            + "транзакции возвращает ту же версию, даже если чужие коммиты легли между")
    public void repeatableReadWithinTransaction(final Arm arm, @TempDir final Path dir) throws Exception {
        final IXdFileStorage s = open(arm, dir, "rep");
        try {
            // seed: счётчик = 0
            s.beginTransaction(TX_TIMEOUT_MS);
            final IXdStorageTransaction seed = s.getTransactionManager().getCurrentTransaction();
            s.save(bean(arm, "rc", 0L), seed);
            s.commitTransaction(seed);

            // читатель: первое чтение (0), транзакция остаётся открытой
            final IXdStorageTransaction reader = s.beginTransaction(TX_TIMEOUT_MS);
            try {
                final ContractBean first = load(s, arm, "rc", reader);
                assertEquals(0L, first.getBalance(), "the first read seeds the snapshot");

                // чужой коммит между чтениями
                s.beginTransaction(TX_TIMEOUT_MS);
                final IXdStorageTransaction writer = s.getTransactionManager().getCurrentTransaction();
                final ContractBean fresh = load(s, arm, "rc", writer);
                fresh.setBalance(42L);
                s.update(fresh, writer);
                s.commitTransaction(writer);

                // повторное чтение в ТОЙ ЖЕ транзакции: та же версия (повторяемое чтение)
                final ContractBean second = load(s, arm, "rc", reader);
                assertEquals(0L, second.getBalance(),
                        "the repeatable read must not see the foreign commit");
                assertTrue(second == first || second.getBalance() == first.getBalance(),
                        "the re-read must serve the transaction's own materialization");
            } finally {
                s.rollbackTransaction(reader);
            }
        } finally {
            s.shutdown();
        }
    }
}
