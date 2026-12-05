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

package io.github.xdstorage.serialization;

import io.github.xdstorage.serialization.yaml.XdStorageYamlIOFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * IOTLLEAK (docs/tasks/2.2.0/67, 2026-12-05): THE CODEC-RETENTION PINS. The IO factories
 * cached their codecs in INSTANCE ThreadLocals; the cached writer strongly references the
 * services locator which references the factory back, which owns the ThreadLocal (the
 * ThreadLocalMap's key) — the value→services→factory→key cycle made every entry ETERNAL,
 * retaining each storage's whole resource/cache graph in every thread that ever wrote
 * through it (measured: ~9.17 MB per open→load→shutdown cycle at 5k records; the
 * scan_cold driver OOM'd a 2 GB heap in ~230 cycles; post-fix residual = 13.5 KB/cycle,
 * the GC noise). The fix = the codecs are fresh per call (they are stateless shells —
 * their metadata caches are the class-level concurrent maps).
 *
 * <p>Pin 1 = the identity contract: two consecutive factory calls hand out DIFFERENT
 * codec instances (pre-fix: the cached instance was returned — RED). Pin 2 = the
 * structural ban: the factory classes declare no ThreadLocal fields (pre-fix: both did —
 * RED). The retention reality is the probe's number in the task file, not a CI pin — a
 * heap-delta assertion would be a flake by construction (the G1's accounting noise).</p>
 */
@DisplayName("IOTLLEAK: кодеки fresh-per-call, пер-поточная state в фабриках запрещена")
public class XdStorageIoCodecRetentionPinTest {

    @Test
    @DisplayName("свежий кодек на каждый вызов фабрики — ни читателя, ни писателя из кэша")
    public void freshCodecsPerCall_NoCachedInstances() {
        final io.github.xdstorage.idgeneration.IXdStorageIdGenerator dummy =
                new io.github.xdstorage.idgeneration.XdStorageDummyIdGenerator();
        final XdStorageYamlIOFactory yamlFactory = new XdStorageYamlIOFactory(
                new io.github.xdstorage.services.XdStorageServicesLocator(), dummy);
        assertNotSame(yamlFactory.newInstanceWriter(), yamlFactory.newInstanceWriter(),
                "the YAML writer must be fresh per call (the ThreadLocal cache retained the storage graph)");
        assertNotSame(yamlFactory.newInstanceReader(), yamlFactory.newInstanceReader(),
                "the YAML reader must be fresh per call");

        final XdStorageDefaultIOFactory xmlFactory = new XdStorageDefaultIOFactory(
                new io.github.xdstorage.services.XdStorageServicesLocator(), dummy);
        assertNotSame(xmlFactory.newInstanceWriter(), xmlFactory.newInstanceWriter(),
                "the XML writer must be fresh per call");
        assertNotSame(xmlFactory.newInstanceReader(), xmlFactory.newInstanceReader(),
                "the XML reader must be fresh per call");
    }

    @Test
    @DisplayName("в фабриках кодеков нет полей ThreadLocal — пер-поточная state структурно запрещена")
    public void noThreadLocalFields_TheStructuralBan() {
        for (final Class<?> factory : new Class<?>[]{XdStorageYamlIOFactory.class,
                XdStorageDefaultIOFactory.class}) {
            for (final Field field : factory.getDeclaredFields()) {
                assertTrue(!java.lang.ThreadLocal.class.isAssignableFrom(field.getType()),
                        factory.getSimpleName() + "." + field.getName() + " is a ThreadLocal — the "
                                + "value→services→factory→key cycle makes the ThreadLocalMap entries eternal "
                                + "(the storage graphs leaked ~9.2 MB per open→load→shutdown cycle at 5k records)");
            }
        }
    }
}
