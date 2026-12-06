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
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;

/** TMEFIX 82 E1: the CLI command runner for the cross-process probe — one process =
 * one command = one fresh JVM (the task-manager CLI shape). Not a JUnit test. */
public final class XdStorageTmeCliProbe {

    public static void main(final String[] args) {
        try {
            final String folder = args[0];
            final String command = args[1];
            final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                    "tmefix-e1-" + System.nanoTime(), folder, 128, FilesFormat.YAML);
            try {
                final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
                if ("addTag".equals(command)) {
                    final TmeTag tag = new TmeTag();
                    tag.setName(args[2]);
                    storage.save(tag, tx);
                    storage.commitTransaction(tx);
                    System.out.println("[CP] OK addTag id=" + tag.getId());
                } else if ("addTask".equals(command)) {
                    final TmeTask task = new TmeTask();
                    task.setStatus("open");
                    for (int i = 2; i < args.length; i++) {
                        task.getTags().add(args[i]);
                    }
                    storage.save(task, tx);
                    storage.commitTransaction(tx);
                    System.out.println("[CP] OK addTask id=" + task.getId());
                } else {
                    System.out.println("[CP] FAIL unknown command " + command);
                    System.exit(2);
                }
            } finally {
                storage.shutdown();
            }
            System.exit(0);
        } catch (final Throwable failure) {
            System.out.println("[CP] FAIL " + failure);
            failure.printStackTrace(System.out);
            System.exit(1);
        }
    }
}
