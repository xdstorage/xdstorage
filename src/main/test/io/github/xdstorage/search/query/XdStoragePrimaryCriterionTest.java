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

package io.github.xdstorage.search.query;

import io.github.xdstorage.search.data.XdStorageSearchIndexRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("XdStoragePrimaryCriterion: критерий по первичному индексному значению")
public class XdStoragePrimaryCriterionTest {

    private static XdStorageSearchIndexRecord recordWithPrimary(final Object primaryValue) {
        final XdStorageSearchIndexRecord record = new XdStorageSearchIndexRecord();
        record.setPrimaryIndexValue(primaryValue);
        return record;
    }

    @Test
    @DisplayName("Хранит оператор и значение")
    public void testExposesOperatorAndValue() {
        final XdStoragePrimaryCriterion criterion = new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS,
                "alpha");

        assertSame(IXdStorageCriterionOperator.EQUALS, criterion.getOperator());
        assertEquals("alpha", criterion.getValue());
    }

    @Test
    @DisplayName("passed применяется к primaryIndexValue записи")
    public void testPassedAgainstPrimaryValue() {
        final XdStoragePrimaryCriterion equals = new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS,
                "alpha");

        assertTrue(equals.passed(recordWithPrimary("alpha")));
        assertFalse(equals.passed(recordWithPrimary("beta")));
        assertFalse(equals.passed(recordWithPrimary(null)));
    }

    @Test
    @DisplayName("EQUALS с null-значением отбирает записи с null-первичным значением")
    public void testEqualsNullPrimary() {
        final XdStoragePrimaryCriterion equalsNull = new XdStoragePrimaryCriterion(IXdStorageCriterionOperator.EQUALS,
                null);

        assertTrue(equalsNull.passed(recordWithPrimary(null)));
        assertFalse(equalsNull.passed(recordWithPrimary("alpha")));
    }

    @Test
    @DisplayName("NOT_EQUALS / IS_NOT_NULL работают по primaryIndexValue")
    public void testOtherOperators() {
        final XdStoragePrimaryCriterion notEquals = new XdStoragePrimaryCriterion(IXdStorageCriterionOperator
                .NOT_EQUALS, "alpha");
        final XdStoragePrimaryCriterion isNotNull = new XdStoragePrimaryCriterion(IXdStorageCriterionOperator
                .IS_NOT_NULL, null);

        assertTrue(notEquals.passed(recordWithPrimary("beta")));
        assertFalse(notEquals.passed(recordWithPrimary("alpha")));

        assertTrue(isNotNull.passed(recordWithPrimary("beta")));
        assertFalse(isNotNull.passed(recordWithPrimary(null)));
    }
}
