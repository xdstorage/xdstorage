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
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.index.XdStorageIndexType;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectIdIndexType;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.docs.ChildJoinProject;
import io.github.xdstorage.docs.ChildJoinTask;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.docs.ChildJoinStatus;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.XdStorageCriterion;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageQueryPlan;
import io.github.xdstorage.search.query.XdStorageRange;
import io.github.xdstorage.search.query.XdStorageSearchQuery;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * МАТРИЦА ВАРИАНТОВ аннотаций поисковых индексов (запрос владельца, 2026-12/10):
 * каждая строка = вариант конфигурации @XdStorageObjectSearchIndex /
 * @XdStorageObjectIdIndexType, живые записи и реальные поисковые ответы.
 *
 * <p>Варианты: V1 одно строковое поле; V2 primary + secondary-фильтр +
 * IS_NULL/IS_NOT_NULL; V3 enum вторичное (SECINDEX 20); V4 enum первичное (TME9 07);
 * V5 List вторичное; V6 числовой primary (диапазоны FP-1a + шейпинг FP-1b);
 * V7 java.time (Instant/LocalDate/LocalDateTime/Duration — объявленные поля);
 * V7b secondary вне indexFieldNames = 0 + WARNING (дисклейм SECINDEX); V8 UUID;
 * V9 малая страница t=8 на 300 записях; V10 child-join (childrenIndexes);
 * V11 Повторяемая аннотация (IDXREPT 23): два индекса класса обслуживают,
 * reopen держит деревья, пин на мета-аннотации; V12 explain Hash/BTree; V4
 * также пинует громкий отказ enum-диапазонов (task 2.3.0/01).</p>
 *
 * <p>Всё на @TempDir; живые базы не затрагиваются.</p>
 */
@DisplayName("МАТРИЦА вариантов поисковых индексов — живые ответы движка")
public class XdStorageIndexVariantsMatrixTest {

    public enum IdxState {
        DONE, OPEN
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "v1_code_idx", indexFieldNames = {"code"})
    public static class V1SingleString {
        @XdStorageObjectId
        private String id;
        private String code;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getCode() { return code; }
        public void setCode(final String code) { this.code = code; }
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "v2_kind_state_idx", indexFieldNames = {"kind", "state"})
    public static class V2TwoField {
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

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "v3_enum_sec_idx", indexFieldNames = {"kind", "state"})
    public static class V3EnumSecondary {
        @XdStorageObjectId
        private String id;
        private String kind;
        private IdxState state;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getKind() { return kind; }
        public void setKind(final String kind) { this.kind = kind; }
        public IdxState getState() { return state; }
        public void setState(final IdxState state) { this.state = state; }
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "v4_enum_prim_idx", indexFieldNames = {"state", "kind"})
    public static class V4EnumPrimary {
        @XdStorageObjectId
        private String id;
        private String kind;
        private IdxState state;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getKind() { return kind; }
        public void setKind(final String kind) { this.kind = kind; }
        public IdxState getState() { return state; }
        public void setState(final IdxState state) { this.state = state; }
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "v5_tags_idx", indexFieldNames = {"kind", "tags"})
    public static class V5ListSecondary {
        @XdStorageObjectId
        private String id;
        private String kind;
        private List<String> tags = new ArrayList<String>();

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getKind() { return kind; }
        public void setKind(final String kind) { this.kind = kind; }
        public List<String> getTags() { return tags; }
        public void setTags(final List<String> tags) { this.tags = tags; }
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "v6_score_idx", indexFieldNames = {"score"})
    public static class V6Numeric {
        @XdStorageObjectId
        private String id;
        private Long score;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public Long getScore() { return score; }
        public void setScore(final Long score) { this.score = score; }
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "v7_at_idx", indexFieldNames = {"at", "day", "stamp", "span"})
    public static class V7Time {
        @XdStorageObjectId
        private String id;
        private Instant at;
        private LocalDate day;
        private LocalDateTime stamp;
        private Duration span;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public Instant getAt() { return at; }
        public void setAt(final Instant at) { this.at = at; }
        public LocalDate getDay() { return day; }
        public void setDay(final LocalDate day) { this.day = day; }
        public LocalDateTime getStamp() { return stamp; }
        public void setStamp(final LocalDateTime stamp) { this.stamp = stamp; }
        public Duration getSpan() { return span; }
        public void setSpan(final Duration span) { this.span = span; }
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "v8_uuid_idx", indexFieldNames = {"code"})
    public static class V8Uuid {
        @XdStorageObjectId
        private String id;
        private UUID code;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public UUID getCode() { return code; }
        public void setCode(final UUID code) { this.code = code; }
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "v9_small_idx", indexFieldNames = {"code"}, t = 8)
    public static class V9SmallPage {
        @XdStorageObjectId
        private String id;
        private String code;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getCode() { return code; }
        public void setCode(final String code) { this.code = code; }
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "v12_hash_idx", indexFieldNames = {"score"})
    public static class V12HashId {
        @XdStorageObjectId
        private String id;
        private Long score;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public Long getScore() { return score; }
        public void setScore(final Long score) { this.score = score; }
    }

    @XdStorageObjectIdIndexType(indexType = XdStorageIndexType.BTree)
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "v12_btree_idx", indexFieldNames = {"score"})
    public static class V12BtreeId {
        @XdStorageObjectId
        private String id;
        private Long score;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public Long getScore() { return score; }
        public void setScore(final Long score) { this.score = score; }
    }

    @TempDir
    Path temp;

    private IXdFileStorage open(final String name) throws Exception {
        return XdStorageProvider.newOrGetFileStorage("idx-matrix-" + name + "-" + System.nanoTime(),
                temp.resolve(name).toString(), XdStorageConfig.builder().build());
    }

    private int sizeOf(final IXdFileStorage storage, final Class<?> cl, final String index,
            final XdStorageSearchQuery query) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        try {
            return storage.load(cl, index, query, tx).size();
        } finally {
            storage.rollbackTransaction(tx);
        }
    }

    @Test
    @DisplayName("V1 одно строковое поле: EQUALS = 1, IN = 2")
    public void v1SingleString() throws Exception {
        final IXdFileStorage s = open("v1");
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            for (final String code : Arrays.asList("alpha", "beta", "gamma", "delta")) {
                final V1SingleString r = new V1SingleString();
                r.setId("id-" + code);
                r.setCode(code);
                s.save(r, tx);
            }
            s.commitTransaction(tx);

            assertEquals(1, sizeOf(s, V1SingleString.class, "v1_code_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, "beta"), null)));
            assertEquals(2, sizeOf(s, V1SingleString.class, "v1_code_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.IN, Arrays.asList("alpha", "delta")), null)));
        } finally {
            s.shutdown();
        }
    }

    @Test
    @DisplayName("V2 два поля: primary seek + secondary-фильтр + IS_NULL/IS_NOT_NULL")
    public void v2TwoFieldSecondaryFilter() throws Exception {
        final IXdFileStorage s = open("v2");
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final String[] states = {"DONE", "DONE", "OPEN", null};
            for (int n = 0; n < states.length; ++n) {
                final V2TwoField r = new V2TwoField();
                r.setId("id-" + n);
                r.setKind("task");
                if (states[n] != null) {
                    r.setState(states[n]);
                }
                s.save(r, tx);
            }
            s.commitTransaction(tx);

            final XdStoragePrimaryCriterion primary = new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.EQUALS, "task");
            assertEquals(2, sizeOf(s, V2TwoField.class, "v2_kind_state_idx",
                    new XdStorageSearchQuery(primary, new XdStorageCriterion("state",
                            IXdStorageCriterionOperator.EQUALS, "DONE"))));
            assertEquals(1, sizeOf(s, V2TwoField.class, "v2_kind_state_idx",
                    new XdStorageSearchQuery(primary, new XdStorageCriterion("state",
                            IXdStorageCriterionOperator.IS_NULL, null))));
            assertEquals(3, sizeOf(s, V2TwoField.class, "v2_kind_state_idx",
                    new XdStorageSearchQuery(primary, new XdStorageCriterion("state",
                            IXdStorageCriterionOperator.IS_NOT_NULL, null))));
        } finally {
            s.shutdown();
        }
    }

    @Test
    @DisplayName("V3 enum вторичное: EQUALS строкой и константой, IN списком констант")
    public void v3EnumSecondary() throws Exception {
        final IXdFileStorage s = open("v3");
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            for (int n = 0; n < 4; ++n) {
                final V3EnumSecondary r = new V3EnumSecondary();
                r.setId("id-" + n);
                r.setKind("task");
                r.setState(n < 2 ? IdxState.DONE : IdxState.OPEN);
                s.save(r, tx);
            }
            s.commitTransaction(tx);
            final XdStoragePrimaryCriterion primary = new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.EQUALS, "task");
            assertEquals(2, sizeOf(s, V3EnumSecondary.class, "v3_enum_sec_idx",
                    new XdStorageSearchQuery(primary, new XdStorageCriterion("state",
                            IXdStorageCriterionOperator.EQUALS, "DONE"))));
            assertEquals(2, sizeOf(s, V3EnumSecondary.class, "v3_enum_sec_idx",
                    new XdStorageSearchQuery(primary, new XdStorageCriterion("state",
                            IXdStorageCriterionOperator.EQUALS, IdxState.DONE))));
            assertEquals(4, sizeOf(s, V3EnumSecondary.class, "v3_enum_sec_idx",
                    new XdStorageSearchQuery(primary, new XdStorageCriterion("state",
                            IXdStorageCriterionOperator.IN,
                            Arrays.asList(IdxState.DONE, IdxState.OPEN)))));
        } finally {
            s.shutdown();
        }
    }

    @Test
    @DisplayName("V4 enum первичное: EQUALS строкой и константой")
    public void v4EnumPrimary() throws Exception {
        final IXdFileStorage s = open("v4");
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            for (int n = 0; n < 4; ++n) {
                final V4EnumPrimary r = new V4EnumPrimary();
                r.setId("id-" + n);
                r.setKind("kind-" + n);
                r.setState(n < 2 ? IdxState.DONE : IdxState.OPEN);
                s.save(r, tx);
            }
            s.commitTransaction(tx);
            assertEquals(2, sizeOf(s, V4EnumPrimary.class, "v4_enum_prim_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, "DONE"), null)));
            assertEquals(2, sizeOf(s, V4EnumPrimary.class, "v4_enum_prim_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, IdxState.DONE), null)));
            // the enum-primary RANGE family refuses loudly (ONE TREE TWO ORDERS, TME9:
            // the tree's name-alphabetical order vs the declaration-ordinal compareTo —
            // a range answer would guess an order; the explicit-order API = task 2.3.0/01)
            try {
                sizeOf(s, V4EnumPrimary.class, "v4_enum_prim_idx",
                        new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                                IXdStorageCriterionOperator.GT, "DONE"), null));
                throw new IllegalStateException("the enum range must refuse loudly");
            } catch (final XdStorageException expected) {
                assertTrue(expected.getMessage().contains("enum"),
                        "the refusal names the enum order conflict: " + expected.getMessage());
            }
            try {
                sizeOf(s, V4EnumPrimary.class, "v4_enum_prim_idx",
                        new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                                IXdStorageCriterionOperator.BETWEEN,
                                new XdStorageRange("DONE", "OPEN")), null));
                throw new IllegalStateException("the enum BETWEEN must refuse loudly");
            } catch (final XdStorageException expected) {
                assertTrue(expected.getMessage().contains("enum"),
                        "the refusal names the enum order conflict: " + expected.getMessage());
            }
        } finally {
            s.shutdown();
        }
    }

    @Test
    @DisplayName("V5 List вторичное: EQUALS по элементу")
    public void v5ListSecondary() throws Exception {
        final IXdFileStorage s = open("v5");
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            for (int n = 0; n < 4; ++n) {
                final V5ListSecondary r = new V5ListSecondary();
                r.setId("id-" + n);
                r.setKind("task");
                r.getTags().add(n < 2 ? "hot" : "cold");
                s.save(r, tx);
            }
            s.commitTransaction(tx);
            assertEquals(2, sizeOf(s, V5ListSecondary.class, "v5_tags_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, "task"),
                            new XdStorageCriterion("tags",
                                    IXdStorageCriterionOperator.EQUALS, "hot"))));
        } finally {
            s.shutdown();
        }
    }

    @Test
    @DisplayName("V6 числовой primary: диапазоны, IN, ORDER BY/LIMIT/OFFSET")
    public void v6NumericRangesAndShaping() throws Exception {
        final IXdFileStorage s = open("v6");
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            for (long v = 0; v < 10; ++v) {
                final V6Numeric r = new V6Numeric();
                r.setId("id-" + v);
                r.setScore(v);
                s.save(r, tx);
            }
            s.commitTransaction(tx);

            assertEquals(4, sizeOf(s, V6Numeric.class, "v6_score_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.GT, 5L), null)));
            assertEquals(5, sizeOf(s, V6Numeric.class, "v6_score_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.GTE, 5L), null)));
            assertEquals(3, sizeOf(s, V6Numeric.class, "v6_score_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.LT, 3L), null)));
            assertEquals(4, sizeOf(s, V6Numeric.class, "v6_score_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN, new XdStorageRange(2L, 5L)), null)));
            assertEquals(3, sizeOf(s, V6Numeric.class, "v6_score_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.IN, Arrays.asList(1L, 5L, 9L)), null)));

            final List<Long> page = scores(s, "v6_score_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN, new XdStorageRange(2L, 5L)), null)
                            .orderByPrimary(false).limit(2).offset(1));
            assertEquals(Arrays.asList(3L, 4L), page, "OFFSET/LIMIT slice the ordered page");

            final List<Long> tail = scores(s, "v6_score_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.BETWEEN, new XdStorageRange(0L, 9L)), null)
                            .orderByPrimary(true).limit(2));
            assertEquals(Arrays.asList(9L, 8L), tail, "DESC tail from the ordered walk");
        } finally {
            s.shutdown();
        }
    }

    private List<Long> scores(final IXdFileStorage s, final String index, final XdStorageSearchQuery query)
            throws Exception {
        final IXdStorageTransaction tx = s.beginTransaction(60_000L);
        final List<Long> out = new ArrayList<Long>();
        try {
            final Collection<?> found = s.load(V6Numeric.class, index, query, tx);
            for (final Object o : found) {
                out.add(((V6Numeric) o).getScore());
            }
        } finally {
            s.rollbackTransaction(tx);
        }
        return out;
    }

    @Test
    @DisplayName("V7 java.time: Instant primary EQUALS + LocalDate/LocalDateTime/Duration критериями")
    public void v7TimeFields() throws Exception {
        final IXdFileStorage s = open("v7");
        try {
            final Instant at0 = Instant.parse("2026-01-01T00:00:00Z");
            final Instant at1 = Instant.parse("2026-06-15T12:00:00Z");
            final LocalDate day0 = LocalDate.of(2026, 1, 2);
            final LocalDateTime stamp0 = LocalDateTime.of(2026, 3, 4, 5, 6);
            final Duration span0 = Duration.ofHours(7);
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            for (int n = 0; n < 4; ++n) {
                final V7Time r = new V7Time();
                r.setId("id-" + n);
                r.setAt(n % 2 == 0 ? at0 : at1);
                r.setDay(day0);
                r.setStamp(stamp0);
                r.setSpan(span0);
                s.save(r, tx);
            }
            s.commitTransaction(tx);
            final XdStoragePrimaryCriterion primary = new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.EQUALS, at0);
            assertEquals(2, sizeOf(s, V7Time.class, "v7_at_idx", new XdStorageSearchQuery(primary, null)));
            // the secondary java.time filters ride an IN-primary so all 4 records are in play
            final XdStoragePrimaryCriterion allTimes = new XdStoragePrimaryCriterion(
                    IXdStorageCriterionOperator.IN, Arrays.asList(at0, at1));
            assertEquals(4, sizeOf(s, V7Time.class, "v7_at_idx",
                    new XdStorageSearchQuery(allTimes, new XdStorageCriterion("day",
                            IXdStorageCriterionOperator.EQUALS, day0))));
            assertEquals(4, sizeOf(s, V7Time.class, "v7_at_idx",
                    new XdStorageSearchQuery(allTimes, new XdStorageCriterion("stamp",
                            IXdStorageCriterionOperator.EQUALS, stamp0))));
            assertEquals(4, sizeOf(s, V7Time.class, "v7_at_idx",
                    new XdStorageSearchQuery(allTimes, new XdStorageCriterion("span",
                            IXdStorageCriterionOperator.EQUALS, span0))));
            // the compound form: the primary's 2 records all carry the same day/stamp/span
            assertEquals(2, sizeOf(s, V7Time.class, "v7_at_idx",
                    new XdStorageSearchQuery(primary, new XdStorageCriterion("day",
                            IXdStorageCriterionOperator.EQUALS, day0))));
        } finally {
            s.shutdown();
        }
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "v7b_at_idx", indexFieldNames = {"at"})
    public static class V7bTime {
        @XdStorageObjectId
        private String id;
        private Instant at;
        private LocalDate day;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public Instant getAt() { return at; }
        public void setAt(final Instant at) { this.at = at; }
        public LocalDate getDay() { return day; }
        public void setDay(final LocalDate day) { this.day = day; }
    }

    @Test
    @DisplayName("V7b: secondary вне indexFieldNames читает null — 0 ответов; "
            + "explain несёт WARNING (дисклейм SECINDEX)")
    public void v7bUndisclosedSecondaryReadsNullsAsDisclosed() throws Exception {
        final IXdFileStorage s = open("v7b");
        try {
            final Instant at0 = Instant.parse("2026-02-01T00:00:00Z");
            final LocalDate day0 = LocalDate.of(2026, 2, 2);
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            for (int n = 0; n < 2; ++n) {
                final V7bTime r = new V7bTime();
                r.setId("id-" + n);
                r.setAt(n == 0 ? at0 : Instant.parse("2026-07-01T00:00:00Z"));
                r.setDay(day0);
                s.save(r, tx);
            }
            s.commitTransaction(tx);
            // the disclosed degradation: 'day' is not in v7b_at_idx — the per-record
            // filter reads nulls and answers 0, however many records the primary matches
            assertEquals(0, sizeOf(s, V7bTime.class, "v7b_at_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, at0),
                            new XdStorageCriterion("day",
                                    IXdStorageCriterionOperator.EQUALS, day0))));
            boolean warned = false;
            final XdStorageQueryPlan plan = s.explain(V7bTime.class, "v7b_at_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, at0),
                            new XdStorageCriterion("day",
                                    IXdStorageCriterionOperator.EQUALS, day0)));
            for (final String postFilter : plan.getPostFilters()) {
                if (postFilter.contains("WARNING: secondary field 'day' is not part of this index")) {
                    warned = true;
                }
            }
            assertTrue(warned, "the explain must carry the SECINDEX degradation warning");
        } finally {
            s.shutdown();
        }
    }

    @Test
    @DisplayName("V8 UUID: EQUALS по коду")
    public void v8Uuid() throws Exception {
        final IXdFileStorage s = open("v8");
        try {
            final java.util.UUID hit = java.util.UUID.randomUUID();
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            for (int n = 0; n < 4; ++n) {
                final V8Uuid r = new V8Uuid();
                r.setId("id-" + n);
                r.setCode(n == 2 ? hit : java.util.UUID.randomUUID());
                s.save(r, tx);
            }
            s.commitTransaction(tx);
            assertEquals(1, sizeOf(s, V8Uuid.class, "v8_uuid_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, hit), null)));
        } finally {
            s.shutdown();
        }
    }

    @Test
    @DisplayName("V9 t=8 на 300 записях: расщепления, точечные ответы, полный обход")
    public void v9SmallPageSplitsKeepTheTreeCorrect() throws Exception {
        final IXdFileStorage s = open("v9");
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            for (int i = 0; i < 300; ++i) {
                final V9SmallPage r = new V9SmallPage();
                r.setId("id-" + i);
                r.setCode(String.format("c-%03d", i));
                s.save(r, tx);
            }
            s.commitTransaction(tx);

            assertEquals(1, sizeOf(s, V9SmallPage.class, "v9_small_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, "c-000"), null)));
            assertEquals(1, sizeOf(s, V9SmallPage.class, "v9_small_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, "c-299"), null)));
            assertEquals(3, sizeOf(s, V9SmallPage.class, "v9_small_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.IN,
                            Arrays.asList("c-000", "c-150", "c-299")), null)));
            assertEquals(300, sizeOf(s, V9SmallPage.class, "v9_small_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.NOT_EQUALS, "__none__"), null)));
        } finally {
            s.shutdown();
        }
    }

    @Test
    @DisplayName("V10 child-join: childrenIndexes связывает родителя с детьми")
    public void v10ChildJoinAnswersThroughMatchedChildren() throws Exception {
        final IXdFileStorage s = open("v10");
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final ChildJoinProject withKids = new ChildJoinProject();
            withKids.setId(1L);
            withKids.setName("parent-with-kids");
            final ChildJoinTask alpha = new ChildJoinTask();
            alpha.setId(10L);
            alpha.setTitle("alpha");
            alpha.setStatus(ChildJoinStatus.OPEN);
            withKids.addTask(alpha);
            final ChildJoinTask beta = new ChildJoinTask();
            beta.setId(11L);
            beta.setTitle("beta");
            beta.setStatus(ChildJoinStatus.OPEN);
            withKids.addTask(beta);
            s.save(withKids, tx);
            final ChildJoinProject childless = new ChildJoinProject();
            childless.setId(2L);
            childless.setName("quiet-project");
            s.save(childless, tx);
            s.commitTransaction(tx);

            final IXdStorageTransaction readTx = s.beginTransaction(60_000L);
            try {
                assertEquals(1, s.load(ChildJoinProject.class, "proj_idx",
                        new XdStorageSearchQuery(null, new io.github.xdstorage.search.query
                                .XdStorageChildCriterion("tasks", ChildJoinTask.class,
                                "title", io.github.xdstorage.search.query
                                .IXdStorageChildCriterionOperator.EQUALS, "alpha")),
                        readTx).size(), "ANY matched child answers the parent once");
            } finally {
                s.rollbackTransaction(readTx);
            }
        } finally {
            s.shutdown();
        }
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    @XdStorageObjectSearchIndex(indexName = "v11_by_name_idx", indexFieldNames = {"name"})
    @XdStorageObjectSearchIndex(indexName = "v11_by_tag_idx", indexFieldNames = {"tag"})
    public static class V11MultiIndex {
        @XdStorageObjectId
        private String id;
        private String name;
        private String tag;

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getName() { return name; }
        public void setName(final String name) { this.name = name; }
        public String getTag() { return tag; }
        public void setTag(final String tag) { this.tag = tag; }
    }

    @Test
    @DisplayName("V11 повторяемая аннотация (IDXREPT 23): оба индекса класса обслуживают, reopen держит деревья")
    public void v11BothIndexesOfTheClassServeAndSurviveReopen() throws Exception {
        final IXdFileStorage s = open("v11");
        try {
            final IXdStorageTransaction tx = s.beginTransaction(60_000L);
            for (int n = 0; n < 3; ++n) {
                final V11MultiIndex r = new V11MultiIndex();
                r.setId("id-" + n);
                r.setName("name-" + n);
                r.setTag("tag-" + n);
                s.save(r, tx);
            }
            s.commitTransaction(tx);
            assertEquals(1, sizeOf(s, V11MultiIndex.class, "v11_by_name_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, "name-1"), null)));
            assertEquals(1, sizeOf(s, V11MultiIndex.class, "v11_by_tag_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, "tag-2"), null)));
        } finally {
            s.shutdown();
        }
        // the reopen: both trees rebuild from the repeated declarations and serve again
        final IXdFileStorage reopened = open("v11");
        try {
            assertEquals(3, sizeOf(reopened, V11MultiIndex.class, "v11_by_name_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.IN,
                            Arrays.asList("name-0", "name-1", "name-2")), null)));
            assertEquals(1, sizeOf(reopened, V11MultiIndex.class, "v11_by_tag_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.EQUALS, "tag-1"), null)));
        } finally {
            reopened.shutdown();
        }
    }

    @Test
    @DisplayName("V11 пин: @XdStorageObjectSearchIndex repeatable — мета-аннотация на месте (IDXREPT 23)")
    public void v11TheSearchIndexAnnotationIsRepeatable() {
        assertTrue(XdStorageObjectSearchIndex.class.isAnnotationPresent(
                        java.lang.annotation.Repeatable.class),
                "the declaration side must honor the builder's repeatable contract "
                        + "(getAnnotationsByType loop; the container "
                        + "XdStorageObjectSearchIndexes synthesizes under the hood)");
    }

    @Test
    @DisplayName("V12 explain: Hash-id рэндж деградирует в SCAN, BTree-id — ordered walk")
    public void v12ExplainHashVsBtreeRangePlans() throws Exception {
        final IXdFileStorage hashStorage = open("v12-hash");
        try {
            final IXdStorageTransaction tx = hashStorage.beginTransaction(60_000L);
            for (long v = 0; v < 5; ++v) {
                final V12HashId r = new V12HashId();
                r.setId("id-" + v);
                r.setScore(v);
                hashStorage.save(r, tx);
            }
            hashStorage.commitTransaction(tx);
            final XdStorageQueryPlan hashPlan = hashStorage.explain(V12HashId.class, "v12_hash_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.GT, 2L), null));
            assertEquals(io.github.xdstorage.search.query.XdStorageQueryPlan.Path.SCAN,
                    hashPlan.getPath(), "the range plan on a Hash id index degrades to SCAN");
            assertTrue(hashPlan.getFallbackReason() != null
                    && hashPlan.getFallbackReason().contains("Hash"),
                    "the degradation names the Hash id index: " + hashPlan.getFallbackReason());
        } finally {
            hashStorage.shutdown();
        }

        final IXdFileStorage btreeStorage = open("v12-btree");
        try {
            final IXdStorageTransaction tx = btreeStorage.beginTransaction(60_000L);
            for (long v = 0; v < 5; ++v) {
                final V12BtreeId r = new V12BtreeId();
                r.setId("id-" + v);
                r.setScore(v);
                btreeStorage.save(r, tx);
            }
            btreeStorage.commitTransaction(tx);
            final XdStorageQueryPlan btreePlan = btreeStorage.explain(V12BtreeId.class, "v12_btree_idx",
                    new XdStorageSearchQuery(new XdStoragePrimaryCriterion(
                            IXdStorageCriterionOperator.GT, 2L), null));
            assertEquals(io.github.xdstorage.search.query.XdStorageQueryPlan.Path.INDEX_RANGE_WALK,
                    btreePlan.getPath(), "the BTree id index serves the ordered range walk");
        } finally {
            btreeStorage.shutdown();
        }
    }
}
