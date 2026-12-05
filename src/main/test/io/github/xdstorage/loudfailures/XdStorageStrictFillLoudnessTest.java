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

package io.github.xdstorage.loudfailures;

import io.github.xdstorage.exceptions.XdStorageRuntimeException;
import io.github.xdstorage.utils.XdStorageObjectUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * LOUDFAILURES (docs/tasks/2.2.0/02): the graph fill (the materialization of a READ
 * result and the rollback restore) must be LOUD when a field accessor fails — the
 * previous blanket swallow returned a HALF-FILLED entity silently (the
 * quiet-wrong-result class). Red-before proven: with a throwing setter/getter the fill
 * completed silently and the field kept the stale value (the pre-fix behavior).
 *
 * <p>The strictness is scoped by the thread-local flag
 * ({@code XdStorageCloningContext.isStrictFill}) — only the graph-fill subtree
 * propagates; the lenient accessor paths (the scanner, the deferred-id wrappers) keep
 * the log-and-continue contract.</p>
 */
@DisplayName("LOUDFAILURES: граф-филл громко отказывает при сбое аксессора поля")
public class XdStorageStrictFillLoudnessTest {

    /** The entity whose setter AND getter throw (the user-class contract broken). */
    public static class ThrowingAccessorsEntity {
        private String ok;
        private String boobyTrapped;

        public String getOk() {
            return ok;
        }

        public void setOk(final String ok) {
            this.ok = ok;
        }

        public String getBoobyTrapped() {
            throw new IllegalStateException("the getter contract broken (the lazy init NPE family)");
        }

        public void setBoobyTrapped(final String boobyTrapped) {
            throw new IllegalStateException("the setter contract broken (the validation family)");
        }
    }

    /** The healthy control entity — the strict fill must not disturb the honest paths. */
    public static class HealthyEntity {
        private String value;

        public String getValue() {
            return value;
        }

        public void setValue(final String value) {
            this.value = value;
        }
    }

    @Test
    @DisplayName("бросающий геттер: fill громко отказывает (тихая полузапись = red-before)")
    public void throwingGetter_FillFailsLoudly() {
        final ThrowingAccessorsEntity source = new ThrowingAccessorsEntity();
        final ThrowingAccessorsEntity target = new ThrowingAccessorsEntity();
        target.setOk("STALE-VALUE");

        // RED-BEFORE (proven 2026-11-30 on the pre-fix tree): this fill completed
        // SILENTLY, the boobyTrapped field of the target stayed null/the stale value —
        // the half-filled entity returned as a good read
        final XdStorageRuntimeException loud = assertThrows(XdStorageRuntimeException.class,
                () -> XdStorageObjectUtils.fillObject(source, target),
                "the fill must refuse loudly when a field getter fails");
        assertTrue(loud.getMessage().contains("graph fill"), "the loud message names the fill: " + loud.getMessage());
        assertNotNull(loud.getCause(), "the accessor failure is the cause chain's root");
    }

    @Test
    @DisplayName("бросающий сеттер: fill громко отказывает (тихая потеря поля = red-before)")
    public void throwingSetter_FillFailsLoudly() {
        final ThrowingAccessorsEntity source = new ThrowingAccessorsEntity();
        final ThrowingAccessorsEntity target = new ThrowingAccessorsEntity();

        // the setter-throw path: the same loud contract
        assertThrows(XdStorageRuntimeException.class,
                () -> XdStorageObjectUtils.fillObject(source, target),
                "the fill must refuse loudly when a field setter fails");
    }

    @Test
    @DisplayName("честная энтити: строгий филл переносит состояние (донор = второй аргумент)")
    public void healthyEntity_FillsThroughTheStrictPath() {
        // THE MECHANICS (clonePojo(parent, src, ...)): the SECOND argument donates its
        // state INTO the first (the receiver) — fillObject(receiver, donor)
        final HealthyEntity receiver = new HealthyEntity();
        final HealthyEntity donor = new HealthyEntity();
        donor.setValue("honest-value");

        XdStorageObjectUtils.fillObject(receiver, donor);

        assertEquals("honest-value", receiver.getValue(),
                "the strict fill must transfer the honest fields unchanged");
    }
}
