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

package io.github.xdstorage.trustbdy;

import app.trustprobe.XdTrustProbe;
import app.trustprobe.XdTrustProbeCell;
import app.trustprobe.XdTrustProbeLeaf;
import app.trustprobe.XdTrustProbePart;
import app.trustprobe.XdTrustProbeState;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.IXdStoragePredicate;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * TRUSTBDY (docs/tasks/2.2.0/37): THE REOPEN PINS for the folder's OWN embedded types.
 *
 * <p>The gate's trust set is the opened folder's declared classes: the {@code data/} and
 * {@code indexes/} directory names. A value object and an enum never own a directory, so
 * the folder an application just wrote REFUSED TO REOPEN: the write session answered its
 * reads from the resource cache and never parsed its own records; the next session did,
 * and the reader named the application's own value-object / enum class in the TRUST
 * BOUNDARY refusal, which the resource layer wrapped as "an unreadable base file".</p>
 *
 * <p>The probe entities live in {@code app.trustprobe} on purpose. Every other entity of
 * the suite sits under {@code io.github.xdstorage.} - the prefix the gate treats as the
 * engine's own ({@code isEngineOwned}) - so the estate could never meet this refusal.</p>
 *
 * <p>Red-before proven 2026-12-03 on main 5a52efd, both formats: the first read after the
 * reopen fails with "resource ... has an unreadable base file and its commit journal
 * carries no recoverable records" (XML: the bare "error by reading resource" wrap - no
 * journal to recover from); the deepest cause: "TRUST BOUNDARY: the data file references
 * the class 'app.trustprobe.XdTrustProbePart' which is NOT declared in this storage".</p>
 */
@DisplayName("TRUSTBDY: встроенные типы своей сущности (value object, enum) переживают reopen")
public class XdStorageTrustBoundaryEmbeddedTypesPinTest {

    @TempDir
    Path folder;

    /** The XML format stores its base file directly: the journal is the YAML-only write path. */
    private static XdStorageConfig configFor(final FilesFormat format) {
        return format == FilesFormat.XML ? XdStorageConfig.builder().journalWrites(false).build()
                : XdStorageConfig.defaults();
    }

    private static IXdFileStorage open(final Path db, final FilesFormat format, final String role) {
        return XdStorageProvider.newOrGetFileStorage("tb-emb-" + role + "-" + System.nanoTime(), db.toString(), 128,
                format, configFor(format));
    }

    /** Writes two probes into a fresh folder and closes it: the reopen parses from disk. */
    private Path writeProbes(final FilesFormat format) throws Exception {
        final Path db = folder.resolve("db-" + format.name());
        final IXdFileStorage writer = open(db, format, "write");
        try {
            final IXdStorageTransaction tx = writer.beginTransaction(60_000L);
            writer.save(probe("p-1", XdTrustProbeState.ARCHIVED, "hull", "mast"), tx);
            writer.save(probe("p-2", XdTrustProbeState.ACTIVE, "keel"), tx);
            writer.commitTransaction(tx);
        } finally {
            writer.shutdown();
        }
        return db;
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(FilesFormat.class)
    @DisplayName("save, shutdown, reopen, load: enum, value object и список value objects читаются с диска")
    public void valueObjectAndEnum_SurviveTheReopen(final FilesFormat format) throws Exception {
        final Path db = writeProbes(format);
        final IXdFileStorage reader = open(db, format, "read");
        try {
            final IXdStorageTransaction tx = reader.beginTransaction(60_000L);
            final XdTrustProbe first = reader.load(XdTrustProbe.class, "p-1", tx);
            assertEquals(XdTrustProbeState.ARCHIVED, first.getState(), "the enum field after the reopen");
            assertEquals("hull", first.getPart().getName(), "the value object after the reopen");
            assertEquals(Integer.valueOf(7), first.getPart().getLeaf().getRank(), "the value object nested inside");
            assertEquals(2, first.getParts().size(), "the list of value objects after the reopen");
            assertEquals("mast", first.getParts().get(1).getName(), "the list keeps its order");
            assertEquals("cell-1", first.getCells().get("by name").get(0).getLabel(),
                    "the value object behind nested generics only (a map of lists) after the reopen");

            final Collection<XdTrustProbe> all = reader.load(XdTrustProbe.class,
                    (IXdStoragePredicate<XdTrustProbe>) object -> true, tx);
            assertEquals(2, all.size(), "the scan after the reopen");
            reader.commitTransaction(tx);
        } finally {
            reader.shutdown();
        }
    }

    private static XdTrustProbe probe(final String id, final XdTrustProbeState state, final String... partNames) {
        final XdTrustProbe probe = new XdTrustProbe();
        probe.setId(id);
        probe.setState(state);
        probe.setPart(new XdTrustProbePart(partNames[0], 3, new XdTrustProbeLeaf(7)));
        final List<XdTrustProbePart> parts = new ArrayList<>();
        for (final String name : partNames) {
            parts.add(new XdTrustProbePart(name, 1, null));
        }
        probe.setParts(parts);
        final Map<String, List<XdTrustProbeCell>> cells = new LinkedHashMap<>();
        // ArrayList, not Collections.singletonList: the XML reader gates the RUNTIME
        // collection class of a nested list too, and java.util.Collections$SingletonList
        // is outside its JDK container vocabulary (a finding of its own, not this pin)
        cells.put("by name", new ArrayList<>(java.util.Collections.singletonList(
                new XdTrustProbeCell("cell-1"))));
        probe.setCells(cells);
        return probe;
    }
}
