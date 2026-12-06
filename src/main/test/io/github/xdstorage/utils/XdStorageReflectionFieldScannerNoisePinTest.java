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

package io.github.xdstorage.utils;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * TMEFIX 82 E6 (docs/tasks/2.3.0/06): the persistence-field scanner keeps the loud
 * "data loss on reload" warning for the ENTITY classes and stays quiet for the
 * engine's OWN internals. The filed shape: every process fired the warning for the
 * B+tree's volatile {@code prewarmChinkGate} (a getter, no setter — live wiring, not
 * data) — 123 occurrences in the filed application log, read by the application as
 * «the engine reports data loss».
 */
@DisplayName("TMEFIX 82 E6: the scanner's loud warning is for entities, not for the engine internals")
public class XdStorageReflectionFieldScannerNoisePinTest {

    @Test
    public void engineInternalsScanQuiet_EntityClassStillWarns() {
        final LoggerContext ctx = (LoggerContext) org.apache.logging.log4j.LogManager.getContext(false);
        final Configuration config = ctx.getConfiguration();
        final CaptureAppender capture = new CaptureAppender();
        capture.start();
        config.getLoggerConfig("io.github.xdstorage.utils.XdStorageReflectionFieldScanner")
                .addAppender(capture, Level.WARN, null);
        ctx.updateLoggers();
        try {
            // THE FILED SHAPE: the engine's own B+tree class carries the getter-only
            // volatile gate — the scan must not fire the entity warning for it.
            final Map<String, XdStorageObjectField> treeFields =
                    XdStorageReflectionFieldScanner.scanFields(io.github.xdstorage.btree.XdStorageBTree.class);
            assertFalse(treeFields.containsKey("prewarmChinkGate"),
                    "the getter-only internal is not a persistence property");
            long engineWarns = 0;
            for (final LogEvent event : capture.snapshot()) {
                if (String.valueOf(event.getMessage().getFormattedMessage()).contains("prewarmChinkGate")) {
                    ++engineWarns;
                }
            }
            assertEquals(0, engineWarns, "the engine's own field must not fire the loud entity warning");

            // THE CONTROL: an entity-shaped class (a getter without a setter) KEEPS the
            // loud warning — the drop-from-persistence signal must survive the fix.
            final Map<String, XdStorageObjectField> entityFields =
                    XdStorageReflectionFieldScanner.scanFields(EntityShape.class);
            assertFalse(entityFields.containsKey("dropped"), "the setter-less entity field is dropped");
            long entityWarns = 0;
            for (final LogEvent event : capture.snapshot()) {
                if (String.valueOf(event.getMessage().getFormattedMessage()).contains("dropped")) {
                    ++entityWarns;
                }
            }
            assertEquals(1, entityWarns, "the setter-less ENTITY field still fires exactly one loud warning");
        } finally {
            config.getLoggerConfig("io.github.xdstorage.utils.XdStorageReflectionFieldScanner")
                    .removeAppender("e6noise-capture");
            ctx.updateLoggers();
            capture.stop();
        }
    }

    /** The entity shape the loud warning exists for: a getter without a matching setter. */
    public static class EntityShape {
        private Long id;
        @SuppressWarnings("unused")
        private String dropped;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getDropped() { return dropped; }
        // no setDropped — the deliberate drop-from-persistence shape
    }

    /** The minimal in-test capture appender (the rollback-cause test's pattern). */
    private static final class CaptureAppender extends AbstractAppender {
        private final List<LogEvent> events = new ArrayList<>();

        private CaptureAppender() {
            super("e6noise-capture", null, null, true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(final LogEvent event) {
            synchronized (events) {
                events.add(event.toImmutable());
            }
        }

        List<LogEvent> snapshot() {
            synchronized (events) {
                return new ArrayList<>(events);
            }
        }
    }
}
