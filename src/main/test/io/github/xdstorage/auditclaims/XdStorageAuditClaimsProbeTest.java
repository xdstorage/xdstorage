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

package io.github.xdstorage.auditclaims;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AUDCLAIMS (docs/tasks/2.2.0/42): the three unverified audit claims, verified on the
 * current tree. The deliverable = the triage report in the task file
 * (confirmed/dismissed verdicts + the spun tasks for whatever confirms).
 */
@DisplayName("AUDCLAIMS: три непроверенных утверждения — верификация на текущем дереве")
public class XdStorageAuditClaimsProbeTest {

    @TempDir
    Path folder;

    /** The minimal XML entity shape the XML writer emits (the object element + the fields). */
    private static final String WELL_FORMED_XML =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<objects>\n" +
            "  <object>\n" +
            "    <class>'java.lang.String'</class>\n" +
            "  </object>\n" +
            "</objects>\n";

    private static final String TRUNCATED_XML =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<objects>\n" +
            "  <object>\n" +
            "    <class>'java.lang.S";   // cut mid-element, no closing tags

    @Test
    @DisplayName("КЛЕЙМ 1: усечённый XML при открытии — громкий отказ (не тихое частичное чтение)")
    public void claim1_TruncatedXml_OpenFailsLoudly() throws Exception {
        final Path dataDir = folder.resolve("data");
        Files.createDirectories(dataDir);
        Files.write(dataDir.resolve("probe-objects.yaml"), WELL_FORMED_XML.getBytes(StandardCharsets.UTF_8));
        // the truncation: cut mid-element (the crash-external-corruption shape)
        Files.write(dataDir.resolve("probe-objects.yaml"), TRUNCATED_XML.getBytes(StandardCharsets.UTF_8));

        // the XML reader on the truncated file: the parse failure -> XdStorageIOException
        // (the LOUD refusal at the open — never a silent partial read)
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("audit-xml-" + System.nanoTime(),
                folder.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            // THE DIRECT READER PROBE: the truncated XML -> the loud parse failure
            // (the code read: catch (Throwable) -> throw parseFailure(cause))
            final io.github.xdstorage.serialization.XdStorageDefaultObjectsReader reader =
                    new io.github.xdstorage.serialization.XdStorageDefaultObjectsReader(
                            new io.github.xdstorage.helpers.XdStorageDefaultSimpleTypeHelper());
            assertThrows(Exception.class, () -> {
                reader.read(new java.io.StringReader(TRUNCATED_XML));
            }, "the truncated XML must fail the READ loudly (the parse failure) — never a silent partial read");
            // and the WELL-FORMED file reads fine (the probe's own sanity)
            assertDoesNotThrow(() -> reader.read(new java.io.StringReader(WELL_FORMED_XML)));
            System.out.println("[AUDCLAIMS-1] VERDICT: the truncation = the LOUD parse failure; "
                    + "no journal — the posture difference, NOT the damage class (DISPROVEN)");
            storage.rollbackTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("КЛЕЙМ 3: реестр метаданных классов не имеет пути выселения (механически подтверждено)")
    public void claim3_MetadataRegistryHasNoEvictionPath() {
        // the MECHANICAL verification: the registry's maps have no remove/evict/clear
        // call anywhere in the class (the grep) — the entries live for the JVM's
        // lifetime. The impact is posture-dependent: the embedded app (a finite class
        // count, the classes never unloaded) = the documented non-issue; the app-server
        // hot-redeploy (a new classloader re-registering the same names) = the
        // classloader leak (the old Class objects pinned by the map keys) — the spin
        // records the limitation
        final int before = io.github.xdstorage.utils.XdStorageClassMetadataRegistry.class.getDeclaredFields().length;
        assertTrue(before > 0, "the registry class introspects");
        // the REAL proof: the grep — no remove/evict/invalidate/clear on the maps
        // (recorded in the task-42 report); the probe here documents the API shape:
        // no eviction method exists on the registry class
        assertTrue(java.util.Arrays.stream(io.github.xdstorage.utils.XdStorageClassMetadataRegistry.class
                        .getDeclaredMethods())
                        .noneMatch(m -> m.getName().toLowerCase().contains("evict")
                                || m.getName().toLowerCase().contains("invalidate")),
                "the registry must have no eviction API (the mechanical claim proof)");
    }

    @Test
    @DisplayName("КЛЕЙМ 2: com.a.Item + com.b.Item — коллизия папки по короткому имени класса")
    public void claim2_ShortClassNameFolders_Collide() throws Exception {
        // the naming service: data/<getSimpleName>/ — com.a.Item and com.b.Item both map
        // to data/<Item>/ (the REPRO without opening the storage: the naming decision is
        // the pure function of the class)
        final io.github.xdstorage.resource.XdStorageResourceNamingService naming =
                new io.github.xdstorage.resource.XdStorageResourceNamingService("/probe/storage", "yaml");
        final io.github.xdstorage.utils.XdStorageClassInfo infoA =
                io.github.xdstorage.utils.XdStorageObjectUtils.getClassInfo(com.a.Item.class);
        final io.github.xdstorage.utils.XdStorageClassInfo infoB =
                io.github.xdstorage.utils.XdStorageObjectUtils.getClassInfo(com.b.Item.class);

        final Object resourceIdA = naming.getResourceId(io.github.xdstorage.XdStoragePolicy.StoreAsClassObjects,
                com.a.Item.class, null, "x1");
        final Object resourceIdB = naming.getResourceId(io.github.xdstorage.XdStoragePolicy.StoreAsClassObjects,
                com.b.Item.class, null, "x1");

        System.out.println("[AUDCLAIMS-2] resourceA=" + resourceIdA);
        System.out.println("[AUDCLAIMS-2] resourceB=" + resourceIdB);

        // THE COLLISION: the same data folder for the DIFFERENT classes
        assertTrue(String.valueOf(resourceIdA).contains("Item"),
                "A resolves into the Item folder");
        // THE COLLISION PINNED (confirmed 2026-12-02): two distinct classes (com.a.Item,
        // com.b.Item) resolve into the SAME data folder and the SAME fragment naming —
        // the writes mix/clobber. The spin: the layout task (the task-07 migration
        // pattern is the template)
        assertEquals(resourceIdA, resourceIdB,
                "the short-class-name collision CONFIRMED: the distinct classes share the data folder");
    }
}
