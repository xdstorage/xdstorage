/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR
 * CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package io.github.xdstorage.search;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Пин SECINDEX P0 (docs/tasks/2.3.0/20): ВТОРИЧНОЕ поле собственного индекса,
 * тип которого — enum (или List&lt;String&gt;), молча не попадало в дерево индекса:
 * гейт сборщика (isSimpleType) не знал enum/Collection. Симптомы на 4 записях
 * (2 DONE, 2 OPEN): EQUALS(DONE)=0, IN=0, IS_NULL=4 (инверсия — «всё null»
 * самосогласованно, но неверно), IS_NOT_NULL=0. GUIDE объявляет enum
 * индексируемым и первичным, и вторичным. Красные до фикса.
 */
@DisplayName("SECINDEX: the enum/List secondary fields of the own index index correctly")
public class XdStorageSecondaryEnumIndexPinTest {

    public enum PinState {
        DONE, OPEN
    }

    /** The subject: the enum SECONDARY field (state), the String primary (kind). */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "sec_enum_idx", indexFieldNames = {"kind", "state"})
    public static class EnumSecondary {
        @XdStorageObjectId
        private String id;
        private String kind;
        private PinState state;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getKind() { return kind; }
        public void setKind(final String kind) { this.kind = kind; }
        public PinState getState() { return state; }
        public void setState(final PinState state) { this.state = state; }
    }

    /** The control: the SAME shape with state as String — worked before. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "sec_str_idx", indexFieldNames = {"kind", "state"})
    public static class StringSecondary {
        @XdStorageObjectId
        private String id;
        private String kind;
        private String state;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getKind() { return kind; }
        public void setKind(final String kind) { this.kind = kind; }
        public String getState() { return state; }
        public void setState(final String state) { this.state = state; }
    }

    /** The control: the enum as the FIRST, PRIMARY field — worked before. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "prim_enum_idx", indexFieldNames = {"state", "kind"})
    public static class EnumPrimary {
        @XdStorageObjectId
        private String id;
        private String kind;
        private PinState state;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getKind() { return kind; }
        public void setKind(final String kind) { this.kind = kind; }
        public PinState getState() { return state; }
        public void setState(final PinState state) { this.state = state; }
    }

    /** The collection control: the List&lt;String&gt; SECONDARY field. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "sec_list_idx", indexFieldNames = {"kind", "tags"})
    public static class ListSecondary {
        @XdStorageObjectId
        private String id;
        private String kind;
        private List<String> tags = new ArrayList<>();

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getKind() { return kind; }
        public void setKind(final String kind) { this.kind = kind; }
        public List<String> getTags() { return tags; }
        public void setTags(final List<String> tags) { this.tags = tags; }
    }

    @TempDir
    Path temp;

    private static final int DONE_RECORDS = 2;
    private static final int ALL_RECORDS = 4;

    private IXdFileStorage open(final String name, final Class<?>... classes) throws Exception {
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("sec-idx-pin-" + name + "-"
                + System.nanoTime(), temp.resolve(name).toString(), XdStorageConfig.builder().build());
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            for (int n = 0; n < ALL_RECORDS; ++n) {
                storage.save(newEntity(storage, classes[0], String.valueOf((char) ('a' + n)), n), tx);
            }
            storage.commitTransaction(tx);
        } catch (final Exception seedFailure) {
            storage.rollbackTransaction(tx);
            throw seedFailure;
        }
        return storage;
    }

    /** Seeds: ids a..d; the first {@code doneCount} records are DONE, the rest OPEN. */
    private static Object newEntity(final IXdFileStorage storage, final Class<?> cl, final String id,
            final int n) throws Exception {
        final Object entity = cl.getDeclaredConstructor().newInstance();
        final java.lang.reflect.Method setId = cl.getMethod("setId", String.class);
        setId.invoke(entity, id);
        final java.lang.reflect.Method setKind = cl.getMethod("setKind", String.class);
        setKind.invoke(entity, "task");
        if (cl == ListSecondary.class) {
            // no state field: the tags carry the split (the List<String> secondary)
            final List<String> tags = new ArrayList<>();
            tags.add("tag-" + (n < DONE_RECORDS ? "done" : "open"));
            cl.getMethod("setTags", List.class).invoke(entity, tags);
            return entity;
        }
        final Class<?> stateType = cl.getMethod("getState").getReturnType();
        final Object stateValue;
        if (stateType == PinState.class) {
            stateValue = n < DONE_RECORDS ? PinState.DONE : PinState.OPEN;
        } else if (stateType == String.class) {
            stateValue = n < DONE_RECORDS ? "DONE" : "OPEN";
        } else {
            stateValue = null;
        }
        if (stateValue != null) {
            cl.getMethod("setState", stateType).invoke(entity, stateValue);
        }
        return entity;
    }

    private int countByState(final IXdFileStorage storage, final Class<?> cl, final String indexName,
            final XdStoragePrimaryCriterion primary, final io.github.xdstorage.search.query.IXdStorageCriterion
            secondary) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            final Collection<?> found = storage.load(cl, indexName,
                    new XdStorageSearchQuery(primary, secondary), tx);
            return found.size();
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    @Test
    @DisplayName("enum-вторичное: EQUALS=2, IN=4, IS_NULL=0, IS_NOT_NULL=4 (через criterion по state)")
    public void enumSecondaryIndexesCorrectly() throws Exception {
        final IXdFileStorage storage = open("enum-sec", EnumSecondary.class);
        try {
            // the primary on the tree key (kind), the SECONDARY criterion on state —
            // the secondary field must be present in the index record's accessors
            // for this filter to answer correctly (the pin's subject)
            assertEquals(DONE_RECORDS, countByState(storage, EnumSecondary.class, "sec_enum_idx",
                            primary("task"), stateEquals("DONE")),
                    "EQUALS(DONE) via the state criterion on the enum secondary");
            assertEquals(ALL_RECORDS, countByState(storage, EnumSecondary.class, "sec_enum_idx",
                            primary("task"), stateIn("DONE", "OPEN")),
                    "IN [DONE, OPEN] via the state criterion on the enum secondary");
            assertEquals(0, countByState(storage, EnumSecondary.class, "sec_enum_idx",
                            primary("task"), stateIs(IXdStorageCriterionOperator.IS_NULL)),
                    "IS_NULL on the indexed enum secondary — the inversion is gone");
            assertEquals(ALL_RECORDS, countByState(storage, EnumSecondary.class, "sec_enum_idx",
                            primary("task"), stateIs(IXdStorageCriterionOperator.IS_NOT_NULL)),
                    "IS_NOT_NULL on the indexed enum secondary");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("контроль: String-вторичное того же вида отвечает верно (было и до фикса)")
    public void stringSecondaryControlStillCorrect() throws Exception {
        final IXdFileStorage storage = open("str-sec", StringSecondary.class);
        try {
            assertEquals(DONE_RECORDS, countByState(storage, StringSecondary.class, "sec_str_idx",
                            primary("task"), stateEquals("DONE")),
                    "EQUALS(DONE) via the state criterion on the String secondary (the control)");
            assertEquals(ALL_RECORDS, countByState(storage, StringSecondary.class, "sec_str_idx",
                            primary("task"), stateIn("DONE", "OPEN")),
                    "IN via the state criterion on the String secondary (the control)");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("контроль: enum как ПЕРВИЧНОЕ поле индексируется (было и до фикса)")
    public void enumPrimaryControlStillCorrect() throws Exception {
        final IXdFileStorage storage = open("enum-prim", EnumPrimary.class);
        try {
            assertEquals(DONE_RECORDS, countByState(storage, EnumPrimary.class, "prim_enum_idx",
                            new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, "DONE"), null),
                    "EQUALS(DONE) on the enum PRIMARY field (the control)");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("List<String>-вторичное: criterion по элементу списка отвечает")
    public void listSecondaryIndexesCorrectly() throws Exception {
        final IXdFileStorage storage = open("list-sec", ListSecondary.class);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            try {
                final int doneTagged = storage.load(ListSecondary.class, "sec_list_idx",
                        new XdStorageSearchQuery(primary("task"), new io.github.xdstorage.search.query
                                .XdStorageCriterion("tags", IXdStorageCriterionOperator.EQUALS,
                                "tag-done")), tx).size();
                assertEquals(DONE_RECORDS, doneTagged,
                        "the List<String> secondary field's criterion answers by the element value");
                reopenedNothing(tx);
            } catch (final Exception readFailure) {
                reopenedNothing(tx);
                throw readFailure;
            }
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("explain честно помечает критерий по полю вне индекса")
    public void explainNamesTheUnindexedSecondaryField() throws Exception {
        final IXdFileStorage storage = open("enum-sec", EnumSecondary.class);
        try {
            // the criterion on a field the index does NOT carry at all (never declared in
            // indexFieldNames — the mis-declared index shape): the plan names the degradation
            final io.github.xdstorage.search.query.XdStorageQueryPlan plan =
                    storage.explain(EnumSecondary.class, "sec_enum_idx",
                    new XdStorageSearchQuery(primary("task"), new io.github.xdstorage.search.query
                            .XdStorageCriterion("ghost_field",
                            IXdStorageCriterionOperator.EQUALS, "x")));
            boolean named = false;
            for (final String postFilter : plan.getPostFilters()) {
                if (postFilter.contains("not part of this index") && postFilter.contains("ghost_field")) {
                    named = true;
                }
            }
            assertTrue(named, "the plan must name the unindexed secondary field: "
                    + plan.getPostFilters());
            // the indexed state field produces NO degradation note
            boolean stateNamed = false;
            for (final String postFilter : plan.getPostFilters()) {
                if (postFilter.contains("not part of this index") && postFilter.contains("'state'")) {
                    stateNamed = true;
                }
            }
            assertTrue(!stateNamed, "the indexed field must not be flagged: " + plan.getPostFilters());
        } finally {
            storage.shutdown();
        }
    }

    private void reopenedNothing(final IXdStorageTransaction tx) throws Exception {
        // the read tx is rolled back by the caller; nothing to release
    }

    private static XdStoragePrimaryCriterion primary(final String value) {
        return new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS, value);
    }

    private static io.github.xdstorage.search.query.IXdStorageCriterion stateEquals(final String value) {
        return new io.github.xdstorage.search.query.XdStorageCriterion("state",
                IXdStorageCriterionOperator.EQUALS, value);
    }

    private static io.github.xdstorage.search.query.IXdStorageCriterion stateIn(final String... values) {
        return new io.github.xdstorage.search.query.XdStorageCriterion("state",
                IXdStorageCriterionOperator.IN, java.util.Arrays.asList(values));
    }

    private static io.github.xdstorage.search.query.IXdStorageCriterion stateIs(
            final IXdStorageCriterionOperator operator) {
        return new io.github.xdstorage.search.query.XdStorageCriterion("state", operator);
    }
}
