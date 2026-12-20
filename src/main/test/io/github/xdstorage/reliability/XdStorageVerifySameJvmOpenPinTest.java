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

package io.github.xdstorage.reliability;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStorageVerifyReport;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TMEFIX 82 E5 (docs/tasks/2.3.0/06): verify() on a folder open in the SAME JVM must
 * name the holder. The filed shape: the application verified its OWN open folder and
 * read the bland «IN USE … WARNINGS» answer as «the folder has warnings» (the engine
 * facts probe: «B verify while open: WARNINGS», records 0 / estimatedRecords 1 — a
 * mid-write snapshot). The fix: the same-JVM holder (the OverlappingFileLockException
 * signature) gets its own finding — THIS process, the mid-write snapshot caveat, the
 * way to the final answer. The severity model is unchanged (the results ARE
 * unreliable → the WARNINGS family); after the shutdown the same folder verifies OK.
 */
@DisplayName("TMEFIX 82 E5: the same-JVM open verify names THIS JVM, the shutdown verify is clean")
public class XdStorageVerifySameJvmOpenPinTest {

    @TempDir
    Path tmp;

    @Test
    public void sameJvmOpenIsNamedAndShutdownVerifiesClean() throws Exception {
        final Path db = tmp.resolve("e5");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("e5-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final Doc d = new Doc();
            d.setName("the doc");
            storage.save(d, tx);
            storage.commitTransaction(tx);

            // THE FILED SHAPE: verify on the folder THIS JVM holds open
            final XdStorageVerifyReport open = XdStorageProvider.verify(db.toFile());
            assertTrue(open.inUse, "the live folder must report in-use");
            assertEquals(XdStorageVerifyReport.Verdict.WARNINGS, open.verdict,
                    "the severity model unchanged: the mid-write results are unreliable");
            assertTrue(open.findings.stream().anyMatch(f -> f.startsWith(
                    "IN USE (this JVM — expected while the sidecar is live)") && f.contains(
                            "THIS process")),
                    "the same-JVM finding must name THIS process and the snapshot caveat — got: "
                            + open.findings);
            assertFalse(open.findings.stream().anyMatch(f -> f.startsWith("IN USE:") && f.contains(
                            "ANOTHER process")),
                    "the same-JVM holder must not be reported as another process");
        } finally {
            storage.shutdown();
        }

        // the aligned answer: after the shutdown the same folder verifies clean
        final XdStorageVerifyReport closed = XdStorageProvider.verify(db.toFile());
        assertFalse(closed.inUse, "the shut-down folder holds no lock");
        assertEquals(XdStorageVerifyReport.Verdict.OK, closed.verdict, "the shutdown verify = OK (the filed R1)");
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
    public static class Doc {
        @XdStorageObjectId
        private Long id;
        private String name;

        public Long getId() { return id; }
        public void setId(final Long id) { this.id = id; }
        public String getName() { return name; }
        public void setName(final String name) { this.name = name; }
    }
}
