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

package io.github.xdstorage.portrel;

import io.github.xdstorage.BinFeasEntity;
import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;

/**
 * PORTREL pin B helper (docs/tasks/2.2.0/52): fills a storage opened with the RELATIVE
 * folder spelling {@code ./pinb-db} from a child process whose working directory is the
 * test's temp dir. The recorded id-index values then carry the CWD-anchored spelling
 * {@code ./pinb-db/data/...}; the parent test (a DIFFERENT working directory) reopens the
 * same folder by its absolute path and must still resolve every record (the tail-cut
 * re-anchor). Test-source main — spawned only by XdStorageRecordedPathsContractTest.
 */
public final class XdStoragePortrelRelativeFillMain {

    private XdStoragePortrelRelativeFillMain() {
    }

    public static void main(final String[] args) {
        try {
            final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                    "portrel-pinb-" + System.nanoTime(), "./pinb-db", 128, FilesFormat.YAML);
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final BinFeasEntity entity = new BinFeasEntity("b1", 2);
            entity.setName("pinb-fill");
            storage.save(entity, tx);
            storage.commitTransaction(tx);
            storage.shutdown();
        } catch (final Throwable failure) {
            failure.printStackTrace();
            Runtime.getRuntime().halt(1);
        }
    }
}
