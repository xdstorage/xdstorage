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

package io.github.xdstorage.tools;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.IndexVerifyReport;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;

import java.nio.file.Paths;

/**
 * E11 (docs/tasks/2.3.0/08): the tools' face of the public index surface —
 * {@code verify-index} (the records-vs-entries parity, read-only) and
 * {@code rebuild-index} (the atomic rebuild from the records). Both are CLASS-AWARE:
 * the entity classes must be on the classpath (the same contract as
 * generate-wrappers) — the commands resolve the class by the FQCN argument and run
 * the engine's facade over an open storage.
 */
public final class IndexOps {

    private IndexOps() {
    }

    public static int run(final String command, final String[] args) {
        if (args.length != 3) {
            System.err.println("usage: " + command + " <folder> <fqcn> <index-name>");
            return 2;
        }
        final String folder = args[0];
        final String fqcn = args[1];
        final String indexName = args[2];
        final Class<?> entity;
        try {
            entity = Class.forName(fqcn);
        } catch (final ClassNotFoundException | LinkageError classesMissing) {
            System.err.println(command + " failed: the entity class " + fqcn + " is not on the classpath"
                    + " — the index operations are class-aware; run with the application's classes"
                    + " (the same contract as generate-wrappers)");
            return 3;
        }
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("xdstorage-index-ops",
                Paths.get(folder).toAbsolutePath().toString(), XdStorageConfig.builder().build());
        try {
            if ("rebuild-index".equals(command)) {
                storage.rebuildSearchIndex(entity, indexName);
                final IndexVerifyReport after = storage.verifySearchIndex(entity, indexName);
                System.out.println("rebuild: " + after.getEntries() + " entries rebuilt for "
                        + fqcn + "." + indexName);
                if (!after.isInParity()) {
                    System.err.println("the rebuilt index is NOT in parity with the records: " + after);
                    return 1;
                }
                return 0;
            }
            final IndexVerifyReport report = storage.verifySearchIndex(entity, indexName);
            System.out.println("verify: " + report);
            if (!report.isInParity()) {
                for (final Object id : report.getMissing()) {
                    System.out.println("  missing (the record has no entry): " + id);
                }
                for (final Object id : report.getStale()) {
                    System.out.println("  stale (the entry has no record): " + id);
                }
                return 1;
            }
            System.out.println("the index is in parity with the records");
            return 0;
        } catch (final Exception failure) {
            System.err.println(command + " failed: " + failure.getMessage());
            return 3;
        } finally {
            storage.shutdown();
        }
    }
}
