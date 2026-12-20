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

import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.annotations.XdStorageParentObject;
import io.github.xdstorage.utils.XdStorageClassInfo;
import io.github.xdstorage.utils.XdStorageClassMetadataRegistry;
import io.github.xdstorage.utils.XdStorageObjectField;
import io.github.xdstorage.utils.XdStorageObjectIdField;
import io.github.xdstorage.utils.XdStorageObjectUtils;


import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.DirectoryStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * DATACLI 83 (docs/tasks/2.2.0/83): the folder's MODEL.yaml — the model metadata that
 * lives IN the storage folder so an agent (or any reader) learns WHAT the data is
 * before touching it: the classes, the fields with the types and the roles, the enum
 * values, the relations, the indexes, the fragment layout and the id-block semantics.
 *
 * <p>THE WRITE CONTRACT: the engine writes the file inside the exclusive folder lock —
 * at the folder creation (the skeleton: the header without classes), at every open
 * (the refresh when the generated content differs from the file — the old folders
 * gain their model lazily at the first open made with the entity classes on the
 * classpath) and when a class saves into the storage for the first time. A READ-ONLY
 * folder is honored: the write failure is logged and skipped — describe still serves
 * the model the loaded classes carry.</p>
 *
 * <p>THE FORM: the CANYAML canon — the 2-space indent per level, LF line endings, no
 * tabs, the quoted scalars — and a structure the standard YAML parsers
 * ({@code yaml.safe_load}, yq) read correctly on the first pass: the classes are a
 * block list of mappings, the enum values are a block list of quoted names. THE ORDER
 * CONTRACTS (deliberate, documented here and in the file): the classes are sorted by
 * the fully-qualified name; the fields are sorted alphabetically by name (the
 * reflection order is JVM-dependent and is never pinned); the enum values are in the
 * SOURCE DECLARATION order (guaranteed by {@link Class#getEnumConstants()}).</p>
 *
 * <p>Not part of the core interfaces — the model namespace composes the public
 * metadata surfaces (the registry and the annotations).</p>
 */
public final class XdStorageModelDescriptor {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(XdStorageModelDescriptor.class);


    /** The descriptor file name, in the folder root next to the format marker. */
    public static final String MODEL_FILE_NAME = "MODEL.yaml";

    private XdStorageModelDescriptor() {
    }

    /**
     * The open-time refresh: regenerates MODEL.yaml when the model the loaded classes
     * carry differs from the file (or the file is absent). The classes the folder's
     * data tree names but this JVM cannot resolve (the foreign class, not on the
     * classpath) are listed as unknown — the descriptor still names them. Quiet on a
     * read-only folder: the write failure is logged and skipped (the compat decision:
     * the read-only mounts never gain the file; describe serves what the memory or an
     * existing file carries).
     *
     * @param folder       the storage folder
     * @param fragmentSize the storage's fragment size (the layout note's number)
     */
    public static void refreshOnOpen(final Path folder, final int fragmentSize) {
        refresh(folder, fragmentSize, java.util.Collections.<Class<?>>emptySet());
    }

    /**
     * The save-time refresh: regenerates with the classes this storage instance has
     * already SAVED explicitly — the data directories may not exist yet at the save
     * moment (the record files land at the commit), so the dir-scan alone would see
     * nothing. The union of the explicit classes and the dir scan is the model.
     *
     * @param folder         the storage folder
     * @param fragmentSize   the storage's fragment size
     * @param explicitClasses the classes known saved (they join the dir-scan result)
     */
    public static void refresh(final Path folder, final int fragmentSize,
                               final java.util.Collection<Class<?>> explicitClasses) {
        try {
            final String generated = generate(folder, fragmentSize, explicitClasses);
            final Path file = folder.resolve(MODEL_FILE_NAME);
            if (Files.exists(file) && new String(Files.readAllBytes(file), StandardCharsets.UTF_8).equals(generated)) {
                return; // unchanged — the file stays byte-identical (no touch, no jitter)
            }
            Files.write(file, generated.getBytes(StandardCharsets.UTF_8));
        } catch (final Throwable openMustNeverBreak) {
            // the compat decision: a read-only mount (or any failure — the descriptor is
            // an auxiliary feature) skips the generation silently-but-logged — describe
            // falls back to the existing file or refuses with the recipe. THE HARD RULE:
            // the storage open must never break because of the descriptor.
            log.warn("MODEL.yaml was not written into {}: {}", String.valueOf(folder),
                    String.valueOf(openMustNeverBreak.getMessage()));
        }
    }

    /**
     * Generates the descriptor text for the folder: the classes the loaded registry
     * carries for the folder's data tree (sorted by the FQCN), plus the unknown-class
     * names the data tree holds without a resolvable class. The text is deterministic
     * for a given model + fragment size.
     *
     * @param folder          the storage folder (the data tree is scanned for the class dirs)
     * @param fragmentSize    the storage's fragment size
     * @param explicitClasses the classes known saved (they join the dir-scan result)
     * @return the MODEL.yaml text
     */
    public static String generate(final Path folder, final int fragmentSize,
                                  final java.util.Collection<Class<?>> explicitClasses) {
        final Set<String> dirNames = dataClassDirs(folder);
        final List<String> lines = new ArrayList<>();
        lines.add("model:");
        lines.add("  format: '1'");
        lines.add("  writtenBy: 'xdstorage 2.2.0 (written at the folder creation, refreshed at the open and on"
                + " the structure changes)'");
        lines.add("  warning: 'read freely - write through the application: the engine owns every write'");
        lines.add("  layout: 'data/<Class>/<Class>-<n>.yaml - up to the fragmentSize records per file,"
                + " the journal appends in between'");
        lines.add("  fragmentSize: '" + fragmentSize + "'");
        lines.add("  idBlocks: 'long ids are allocated in blocks of 100 per class per open: a new process"
                + " continues from the next block start, so ids are not consecutive across processes'");
        lines.add("  fieldOrder: 'alphabetical by field name'");
        lines.add("  enumOrder: 'the source declaration order of the enum'");
        lines.add("classes:");
        final List<Class<?>> known = new ArrayList<>();
        for (final Class<?> cl : XdStorageClassMetadataRegistry.registeredClasses()) {
            if (!isMachinery(cl) && dirNames.contains(cl.getSimpleName())) {
                known.add(cl);
            }
        }
        for (final Class<?> cl : explicitClasses == null ? java.util.Collections.<Class<?>>emptySet()
                : explicitClasses) {
            // the engine's internal saves (the B+trees, the counters) pass through the
            // public save path too — the machinery filter applies to the explicit list
            // exactly as it does to the dir scan
            if (!isMachinery(cl) && !known.contains(cl)) {
                known.add(cl);
            }
        }
        // the lazy-model resolution: a data directory whose class is not registered YET
        // (the registry fills on the first use) still names its class in the fragment
        // files themselves (`class: '<fqcn>'`) — one file read gives the FQCN, and if
        // the class is on the classpath the FULL row is served (the app-open case)
        final List<String> unknown = new ArrayList<>(dirNames);
        for (final Class<?> cl : known) {
            unknown.remove(cl.getSimpleName());
        }
        Collections.sort(unknown);
        for (final String name : unknown) {
            final Class<?> resolved = resolveFromDataDir(folder, name);
            if (resolved != null && !isMachinery(resolved)) {
                known.add(resolved);
                continue;
            }
            lines.add("- class: '" + name + "'");
            lines.add("  note: 'the data tree names this class but it is not on this JVM's classpath -"
                    + " the fields are unknown here'");
        }
        known.sort((a, b) -> a.getName().compareTo(b.getName()));
        for (final Class<?> cl : known) {
            appendClass(lines, cl);
        }
        return String.join("\n", lines) + "\n";
    }

    /**
     * Reads the class's first fragment file far enough to find its {@code class: '<fqcn>'}
     * line and resolves the name against the registry/loaders. Best-effort: {@code null}
     * when the folder is empty, the file is unreadable, or the class is not loadable.
     */
    private static Class<?> resolveFromDataDir(final Path folder, final String simpleName) {
        final Path data = folder.resolve("data").resolve(simpleName);
        if (!Files.isDirectory(data)) {
            return null;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(data, simpleName + "-*.yaml")) {
            for (final Path fragment : stream) {
                final String text = new String(Files.readAllBytes(fragment), StandardCharsets.UTF_8);
                for (final String line : text.split("\n")) {
                    final String trimmed = line.trim();
                    if (trimmed.startsWith("class: '")) {
                        final String fqcn = trimmed.substring("class: '".length(),
                                trimmed.length() - 1);
                        try {
                            return XdStorageClassMetadataRegistry.resolveOrThrow(fqcn);
                        } catch (final ClassNotFoundException notLoadable) {
                            return null;
                        }
                    }
                }
            }
        } catch (final IOException readFailure) {
            log.warn("MODEL.yaml: {} cannot be resolved from its data files: {}", simpleName,
                    readFailure.getMessage());
        }
        return null;
    }

    /**
     * Reads and parses MODEL.yaml into the structured form: a map with the
     * {@code model} subtree (the header notes) and the {@code classes} list (the
     * class maps with {@code fields}/{@code indexes}/{@code enum} lists). The values
     * are strings (the file carries the metadata, not data). Returns {@code null}
     * when the folder carries no MODEL.yaml.
     *
     * @param folder the storage folder
     * @return the parsed model, or {@code null} when the file is absent
     * @throws IOException when the file exists but cannot be read or parsed
     */
    public static Map<String, Object> describe(final Path folder) throws IOException {
        final Path file = folder.resolve(MODEL_FILE_NAME);
        if (!Files.isRegularFile(file)) {
            return null;
        }
        final String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        return new ModelYamlReader(text).parse();
    }

    /**
     * The engine's OWN persistence-machinery packages — their records live in the data
     * tree too (the B+trees, the index records, the counters) but they are not the
     * application's model: describe exists to answer «what is the DATA», and the
     * machinery rows would bury the answer. The entity-shaped packages (the tests'
     * fixtures included — they live under io.github.xdstorage too) stay in.
     */
    private static final String[] MACHINERY_PACKAGES = {
            "io.github.xdstorage.btree.", "io.github.xdstorage.index.", "io.github.xdstorage.structure.",
            "io.github.xdstorage.serialization.", "io.github.xdstorage.idgeneration.",
            "io.github.xdstorage.resource.", "io.github.xdstorage.fts.",
    };

    /**
     * {@code true} when the class is the engine's persistence machinery, not the data.
     * The save hook uses it too: the engine's own records travel the public save path.
     *
     * @param cl the class to test
     * @return {@code true} when the class is the engine's machinery
     */
    public static boolean isMachinery(final Class<?> cl) {
        return isMachinery(cl.getName());
    }

    /**
     * The name-based form of {@link #isMachinery(Class)} — for the readers that work
     * from MODEL.yaml/describe() rows without the classes on the classpath
     * (DESCRIBE 2.3.0/65: the derived-class registry; the FTS catalogue records
     * {@code io.github.xdstorage.fts.} are the engine's rebuildable index state, not
     * the application's data).
     *
     * @param className the fully-qualified class name to test
     * @return {@code true} when the name belongs to the engine's machinery
     */
    public static boolean isMachinery(final String className) {
        if (className == null) {
            return false;
        }
        for (final String prefix : MACHINERY_PACKAGES) {
            if (className.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static void appendClass(final List<String> lines, final Class<?> cl) {
        final XdStorageClassInfo info = XdStorageObjectUtils.getClassInfo(cl);
        lines.add("- class: '" + cl.getName() + "'");
        lines.add("  policy: '" + info.getPolicy() + "'");
        final XdStorageObjectIdField idField = info.getIdField();
        if (idField != null && idField.getName() != null) {
            lines.add("  idField: '" + idField.getName() + " ("
                        + (idField.field != null ? idField.field.getType().getName() : "?")
                        + ", engine-generated)'");
        }
        appendIndexes(lines, cl);
        // 47 FTS (the design §2): the agent-readable fulltext inventory — the FTS
        // availability without the classpath
        appendFullText(lines, cl);
        lines.add("  fields:");
        final Map<String, XdStorageObjectField> fields = new TreeMap<>();
        for (final XdStorageObjectField field : info.getFields().values()) {
            if (field.getName() != null) {
                fields.put(field.getName(), field);
            }
        }
        for (final XdStorageObjectField field : fields.values()) {
            appendField(lines, field);
        }
    }

    private static void appendIndexes(final List<String> lines, final Class<?> cl) {
        final XdStorageObjectSearchIndex[] indexes =
                cl.getAnnotationsByType(XdStorageObjectSearchIndex.class);
        if (indexes.length == 0) {
            return;
        }
        lines.add("  indexes:");
        for (final XdStorageObjectSearchIndex index : indexes) {
            lines.add("  - name: '" + index.indexName() + "'");
            lines.add("    fields: '" + String.join(", ", index.indexFieldNames()) + "'");
            // APPASKS A-4 (docs/tasks/2.3.0/12): the unique flag lands in the model
            // inventory — the agents and the tools read it without the classpath.
            if (index.unique()) {
                lines.add("    unique: true");
            }
        }
    }

    /** 47 FTS: the class's fulltext block — the annotated field names only (the
     *  classes without the FTS fields carry no block). */
    private static void appendFullText(final List<String> lines, final Class<?> cl) {
        final XdStorageClassInfo info = XdStorageObjectUtils.getClassInfo(cl);
        if (info.getFtsFields().isEmpty()) {
            return;
        }
        lines.add("  fulltext:");
        lines.add("    fields: '" + String.join(", ", info.getFtsFields().keySet()) + "'");
    }

    private static void appendField(final List<String> lines, final XdStorageObjectField field) {
        lines.add("  - name: '" + field.getName() + "'");
        final Class<?> valueType = field.getFieldInfo() != null
                ? field.getFieldInfo().getValueClass()
                : null;
        lines.add("    type: '" + resolveDisplayType(field) + "'");
        final java.lang.reflect.Field declared = field.field;
        if (declared != null && declared.getType().isEnum()) {
            lines.add("    enum:");
            for (final Object constant : declared.getType().getEnumConstants()) {
                lines.add("    - '" + constant + "'");
            }
        }
        if (field.isIdField()) {
            lines.add("    role: 'id, engine-generated'");
            return;
        }
        final Class<?> target = resolveRelationTarget(field);
        if (field.field != null && field.field.getAnnotation(XdStorageParentObject.class) != null
                && target != null) {
            lines.add("    role: 'parent reference -> " + target.getSimpleName() + "'");
            return;
        }
        if (field.field != null && field.field.getAnnotation(XdStorageAutoSave.class) != null
                && target != null) {
            lines.add("    role: 'auto-save collection -> " + target.getSimpleName() + "'");
            return;
        }
        if (field.isParent() && target != null) {
            lines.add("    role: 'parent reference -> " + target.getSimpleName() + "'");
        }
    }

    /** The field's display type: the element type for the containers, the declared type otherwise. */
    private static String resolveDisplayType(final XdStorageObjectField field) {
        if (field.getFieldInfo() == null) {
            return field.field != null ? String.valueOf(field.field.getType()) : "unknown";
        }
        final Class<?> valueClass = field.getFieldInfo().getValueClass();
        final java.lang.reflect.Field declared = field.field;
        if (field.getFieldInfo().isCollection() && valueClass != null) {
            return "java.util.List<" + valueClass.getName() + ">";
        }
        if (field.getFieldInfo().isMap() && valueClass != null) {
            return "java.util.Map<" + (field.getFieldInfo().getMapKeyClass() != null
                    ? field.getFieldInfo().getMapKeyClass().getName() : "?") + ", "
                    + valueClass.getName() + ">";
        }
        if (field.getFieldInfo().isArray() && valueClass != null) {
            return valueClass.getName() + "[]";
        }
        return declared != null ? declared.getType().getName() : String.valueOf(valueClass);
    }

    /** The relation target: the AutoSave element class, or the parent-reference's declared type. */
    private static Class<?> resolveRelationTarget(final XdStorageObjectField field) {
        if (field.getFieldInfo() == null) {
            return null;
        }
        final Class<?> valueClass = field.getFieldInfo().getValueClass();
        if (valueClass != null && !valueClass.isPrimitive()) {
            return valueClass;
        }
        return null;
    }

    /** The data tree's class directory names (the simple names), sorted. */
    private static Set<String> dataClassDirs(final Path folder) {
        final Path data = folder.resolve("data");
        final Set<String> names = new TreeSet<>();
        if (!Files.isDirectory(data)) {
            return names;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(data)) {
            for (final Path entry : stream) {
                if (Files.isDirectory(entry)) {
                    names.add(entry.getFileName().toString());
                }
            }
        } catch (final IOException walkFailure) {
            log.warn("MODEL.yaml: the data tree of {} cannot be scanned: {}", String.valueOf(folder),
                    walkFailure.getMessage());
        }
        return names;
    }

    /**
     * The MODEL.yaml read = the structure-only parse (the shared reader; the class
     * names in the file are never resolved).
     */
    private static final class ModelYamlReader {

        private ModelYamlReader(final String text) throws IOException {
            this.text = text;
        }

        private final String text;

        private Map<String, Object> parse() throws IOException {
            return YamlStructureReader.parse(text);
        }
    }
}
