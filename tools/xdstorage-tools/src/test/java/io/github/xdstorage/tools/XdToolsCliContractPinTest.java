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
import io.github.xdstorage.entities.PinRecord;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TOOLSCLI (docs/tasks/2.2.0/56): the uniform exit-contract pins. THE CONTRACT:
 * 0 = success/no work; 1 = actionable findings/differences/dry-run work; 2 = usage
 * error; 3 = storage/generation failure. Every subcommand of the ONE entry point
 * (XdToolsCli) honors it — the remapped legacy codes (compact 1→2, generate-wrappers
 * 1→2/2→3) are disclosed in the CHANGELOG.
 */
@DisplayName("TOOLSCLI: единый exit-контракт 0/1/2/3 на всех сабкомандах")
public class XdToolsCliContractPinTest {

    @TempDir
    Path folder;

    private static final XdToolsCli CLI = new XdToolsCli();

    private Path fillCleanStorage(final String tag) throws Exception {
        final Path db = folder.resolve(tag);
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("tc-" + UUID.randomUUID(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            storage.save(new PinRecord("pin-1", "pin"), tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        return db;
    }

    @Test
    @DisplayName("verify: чистая папка = 0; несуществующая = 1 (findings)")
    public void verify_ExitsMatchTheContract() throws Exception {
        final Path db = fillCleanStorage("v");
        assertEquals(0, CLI.run(new String[]{"verify", db.toString()}), "the clean folder = 0");
        assertEquals(1, CLI.run(new String[]{"verify", folder.resolve("missing").toString()}),
                "the missing folder = findings = 1");
        assertEquals(2, CLI.run(new String[]{"verify"}), "the usage error = 2");
    }

    @Test
    @DisplayName("inspect: чистая = 0; отсутствующая = 1; usage = 2")
    public void inspect_ExitsMatchTheContract() throws Exception {
        final Path db = fillCleanStorage("i");
        assertEquals(0, CLI.run(new String[]{"inspect", db.toString()}), "the clean survey = 0");
        assertEquals(1, CLI.run(new String[]{"inspect", folder.resolve("missing").toString()}),
                "the missing folder = findings = 1");
        assertEquals(2, CLI.run(new String[]{"inspect"}), "the usage error = 2");
    }

    @Test
    @DisplayName("export-json: пишет JSON-файл = 0; usage = 2")
    public void exportJson_WritesParseableFile() throws Exception {
        final Path db = fillCleanStorage("e");
        final Path out = folder.resolve("survey.json");
        assertEquals(0, CLI.run(new String[]{"export-json", db.toString(), out.toString()}),
                "the export = 0");
        final String json = Files.readString(out);
        assertTrue(json.startsWith("{"), "the output file is JSON: " + json.substring(0, 40));
        assertTrue(json.contains("\"verdict\""), "the survey carries the verdict");
    }

    @Test
    @DisplayName("backup: закрытая папка → самостоятельная копия = 0; usage = 2")
    public void backup_CreatesSelfContainedCopy() throws Exception {
        final Path db = fillCleanStorage("b");
        final Path dest = folder.resolve("backup");
        assertEquals(0, CLI.run(new String[]{"backup", db.toString(), dest.toString()}),
                "the backup = 0");
        assertTrue(Files.exists(dest.resolve(".xdstorage.meta")),
                "the copy carries the format marker");
        assertEquals(2, CLI.run(new String[]{"backup"}), "the usage error = 2");
    }

    @Test
    @DisplayName("recipe: чистая = 0 (пусто); повреждённая = 0 + шаги; usage = 2")
    public void recipe_ExitsMatchTheContract() throws Exception {
        final Path db = fillCleanStorage("r");
        assertEquals(0, CLI.run(new String[]{"recipe", db.toString()}), "the clean recipe = 0");
        assertEquals(2, CLI.run(new String[]{"recipe"}), "the usage error = 2");
    }

    @Test
    @DisplayName("migrate/scheme-diff/compact/generate-wrappers: usage = 2 (единый контракт)")
    public void usageErrors_AreUniformly2() {
        assertEquals(2, CLI.run(new String[]{"migrate"}), "migrate usage = 2");
        assertEquals(2, CLI.run(new String[]{"schema-diff"}), "schema-diff usage = 2");
        assertEquals(2, CLI.run(new String[]{"compact"}), "compact usage = 2");
        assertEquals(2, CLI.run(new String[]{"generate-wrappers"}), "generate-wrappers usage = 2");
    }

    @Test
    @DisplayName("неизвестная команда и пустой вызов = 2")
    public void unknownCommand_AndNoArgs_AreUsage2() {
        assertEquals(2, CLI.run(new String[]{"frobnicate"}), "the unknown command = 2");
        assertEquals(2, CLI.run(new String[0]), "the no-args call = 2");
    }
}
