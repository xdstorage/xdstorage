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

package io.github.xdstorage.model;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DATACLI 83 (docs/tasks/2.2.0/83): MODEL.yaml lives in the folder. The pinned cells:
 * the fresh folder gains the skeleton at creation; the first save grows the class in;
 * an OLD folder gains its model lazily at the first open; the file parses back into
 * the meaningful structure with the standard YAML (the python-yaml shape contract —
 * the same parse the yq/agents would do).
 */
@DisplayName("DATACLI 83: MODEL.yaml — the engine writes the model metadata into the folder")
public class XdStorageModelDescriptorPinTest {

    @TempDir
    Path tmp;

    @Test
    @DisplayName("the fresh folder gains the skeleton at creation; the first save grows the class in")
    public void freshFolderSkeletonThenGrows() throws Exception {
        final Path db = tmp.resolve("fresh");
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("dcli-fresh-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final Path model = db.resolve(XdStorageModelDescriptor.MODEL_FILE_NAME);
            assertTrue(Files.isRegularFile(model), "MODEL.yaml exists at the folder creation");
            final String skeleton = new String(Files.readAllBytes(model), "UTF-8");
            assertTrue(skeleton.contains("read freely"), "the read-freely warning is in the header");
            assertTrue(skeleton.contains("blocks of 100"), "the id-block semantics are named");

            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final PinProject project = new PinProject();
            project.setName("P");
            storage.save(project, tx);
            final PinTask task = new PinTask();
            task.setTitle("t");
            task.setStatus(PinStatus.OPEN);
            storage.save(task, tx);
            tx.commit();

            final String grown = new String(Files.readAllBytes(model), "UTF-8");
            assertTrue(grown.contains("PinTask"), "the saved class joined the model");
            assertTrue(grown.contains("'DRAFT'") && grown.contains("'DONE'"),
                    "the enum values are in the file");
            assertTrue(grown.contains("parent reference -> PinProject"), "the parent link is named");
            assertTrue(grown.contains("by_status"), "the search index is named");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("the OLD folder gains its model lazily at the first open; the parse gives the real structure")
    public void oldFolderLazyGenerationAndParse() throws Exception {
        final Path db = tmp.resolve("old");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("dcli-old-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final PinTask task = new PinTask();
            task.setTitle("t");
            task.setStatus(PinStatus.WIP);
            storage.save(task, tx);
            tx.commit();
            // emulate the pre-DATACLI folder: the model file is gone at the shutdown
            Files.delete(db.resolve(XdStorageModelDescriptor.MODEL_FILE_NAME));
        } finally {
            storage.shutdown();
        }
        assertTrue(!Files.exists(db.resolve(XdStorageModelDescriptor.MODEL_FILE_NAME)),
                "the old-folder cell: the model is absent before the open");

        storage = XdStorageProvider.newOrGetFileStorage("dcli-old-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            assertTrue(Files.isRegularFile(db.resolve(XdStorageModelDescriptor.MODEL_FILE_NAME)),
                    "the old folder gains MODEL.yaml at the open");

            final Map<String, Object> model = XdStorageModelDescriptor.describe(db);
            assertNotNull(model, "the descriptor parses the file back");
            final Map<String, Object> header = castMap(model.get("model"));
            assertEquals("1", String.valueOf(header.get("format")), "the model format version");
            assertTrue(String.valueOf(header.get("warning")).contains("read freely"),
                    "the warning survives the round-trip");
            final List<?> classes = castList(model.get("classes"));
            assertEquals(1, classes.size(), "the folder carries exactly one class");
            final Map<String, Object> taskModel = castMap(classes.get(0));
            assertTrue(String.valueOf(taskModel.get("class")).endsWith("PinTask"), "the class FQCN");
            final List<?> fields = castList(taskModel.get("fields"));
            Map<String, Object> statusField = null;
            for (final Object fieldObject : fields) {
                final Map<String, Object> field = castMap(fieldObject);
                if ("status".equals(String.valueOf(field.get("name")))) {
                    statusField = field;
                }
            }
            assertNotNull(statusField, "the status field is described");
            final List<?> enumValues = castList(statusField.get("enum"));
            assertEquals(4, enumValues.size(), "the four enum constants");
            assertEquals("DRAFT", String.valueOf(enumValues.get(0)), "the declaration order (DRAFT first)");
            assertEquals("DONE", String.valueOf(enumValues.get(3)), "the declaration order (DONE last)");
            // THE STANDARD-READER CONTRACT: the same lines a standard YAML parser would see
            // give the field list alphabetically and the index row
            final List<String> fieldNames = new ArrayList<>();
            for (final Object fieldObject : fields) {
                fieldNames.add(String.valueOf(castMap(fieldObject).get("name")));
            }
            final List<String> sorted = new ArrayList<>(fieldNames);
            java.util.Collections.sort(sorted);
            assertEquals(sorted, fieldNames, "the fields are alphabetical (the documented order)");
            final List<?> indexes = castList(taskModel.get("indexes"));
            assertEquals(1, indexes.size(), "the index row");
            assertEquals("by_status", String.valueOf(castMap(indexes.get(0)).get("name")), "the index name");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("THE STANDARD-READER CONTRACT: python yaml.safe_load gives the meaningful structure")
    public void pythonSafeLoadReadsTheModel() throws Exception {
        final Path db = tmp.resolve("py");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("dcli-py-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final PinTask task = new PinTask();
            task.setTitle("t");
            task.setStatus(PinStatus.OPEN);
            storage.save(task, tx);
            tx.commit();
        } finally {
            storage.shutdown();
        }
        // THE GATE: the raw experiment's trap — the record files' `object:`-empty form
        // parses FLAT with yaml.safe_load; MODEL.yaml must NOT repeat it: the first
        // safe_load answers the real structure (the classes list, the enum list).
        final boolean pythonYamlAvailable = isPythonYamlAvailable();
        org.junit.jupiter.api.Assumptions.assumeTrue(pythonYamlAvailable,
                "python3 + PyYAML not on this box — the standard-reader cell is assumption-gated");
        final Path model = db.resolve(XdStorageModelDescriptor.MODEL_FILE_NAME);
        final String script = "import yaml, json\n"
                + "d = yaml.safe_load(open('" + model + "'))\n"
                + "assert isinstance(d, dict) and 'classes' in d and 'model' in d, d.keys()\n"
                + "c = d['classes'][0]\n"
                + "assert c['class'].endswith('PinTask'), c\n"
                + "enums = [f['enum'] for f in c['fields'] if f['name'] == 'status'][0]\n"
                + "assert enums == ['DRAFT', 'OPEN', 'WIP', 'DONE'], enums\n"
                + "assert c['indexes'][0]['name'] == 'by_status', c['indexes']\n"
                + "print('SAFE_LOAD_OK')\n";
        final Process process = new ProcessBuilder("python3", "-c", script)
                .redirectErrorStream(true).start();
        final String output = new String(streamBytes(process), "UTF-8");
        process.waitFor();
        assertTrue(output.contains("SAFE_LOAD_OK"),
                "yaml.safe_load must answer the real structure without reconstruction; got: " + output);
    }

    /** Java 8: no InputStream.readAllBytes — the drain loop. */
    private static byte[] streamBytes(final Process process) throws java.io.IOException {
        final java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        final byte[] chunk = new byte[4096];
        int read;
        try (java.io.InputStream stream = process.getInputStream()) {
            while ((read = stream.read(chunk)) != -1) {
                buffer.write(chunk, 0, read);
            }
        }
        return buffer.toByteArray();
    }

    private static boolean isPythonYamlAvailable() {
        try {
            final Process probe = new ProcessBuilder("python3", "-c", "import yaml")
                    .redirectErrorStream(true).start();
            probe.waitFor();
            return probe.exitValue() == 0;
        } catch (final Exception unavailable) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(final Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<?> castList(final Object value) {
        return (List<?>) value;
    }
}
