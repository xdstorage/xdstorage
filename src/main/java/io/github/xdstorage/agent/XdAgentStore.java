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

package io.github.xdstorage.agent;

import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStorageVerifyReport;

import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AGENT (docs/tasks/2.2.0/18): the agent-surface facade — the read-only memory-store
 * entry points over the engine's public building blocks. THE HARD RULE honored: the
 * core interfaces (IXdStorage / IXdFileStorage / XdStorageProvider) are untouched —
 * this class COMPOSES them from its own namespace.
 *
 * <p><b>The read-only contract.</b> {@link #inspect} never opens the engine, never
 * takes the folder lock, never writes: it is the verifier's lock-free tokenizer-level
 * walk reshaped for agents. There are no write methods on this surface — an agent
 * writes through the normal embedded open (the application's decision, gated by the
 * trust boundary, docs/tasks/2.2.0/37). The torn-reads honesty: inspect a CLOSED
 * folder or a snapshot copy — after PORTREL a plain {@code cp -r} copy is
 * self-contained and safe to inspect anywhere; a live-folder inspection is best-effort
 * (the torn files report as findings, never as exceptions thrown at the agent).</p>
 */
public final class XdAgentStore {

    private XdAgentStore() {
    }

    /**
     * The read-only folder inspection: the format marker, the overall verdict, the
     * per-class record/index counts and the findings — WITHOUT opening the engine (no
     * locks, no writes; the folder is byte-identical after — pinned).
     *
     * @param folder the storage folder to survey
     * @return the inspection (JSON-serializable via {@link XdAgentJson#toJson})
     */
    public static Map<String, Object> inspect(final Path folder) {
        final XdStorageVerifyReport report = XdStorageProvider.verify(folder);
        final Map<String, Object> inspection = new LinkedHashMap<>();
        inspection.put("folder", String.valueOf(folder));
        inspection.put("verdict", String.valueOf(report.verdict));
        if (report.formatVersion != null) {
            inspection.put("formatVersion", report.formatVersion);
        }
        final List<Map<String, Object>> classes = new ArrayList<>();
        final Map<String, long[]> counters = new LinkedHashMap<>();   // name -> [records, index entries]
        final Map<String, Long> journalRecords = new LinkedHashMap<>(); // MULTIAGENT (59)
        for (final XdStorageVerifyReport.FileReport file : report.files) {
            // the per-class aggregation: the file paths spell data/<Class>/... or
            // indexes/<Class>/... regardless of the file kind (the base/index/journal rows)
            final String name = file.path;
            final int dataSlash = name.indexOf("data/");
            final int indexSlash = name.indexOf("indexes/");
            if (dataSlash >= 0) {
                final String rest = name.substring(dataSlash + 5);
                final int slash = rest.indexOf('/');
                if (slash > 0) {
                    final long[] c = counters.computeIfAbsent(rest.substring(0, slash), k -> new long[2]);
                    c[0] += file.entries;
                }
            } else if (indexSlash >= 0) {
                final String rest = name.substring(indexSlash + 8);
                final int slash = rest.indexOf('/');
                if (slash > 0) {
                    final long[] c = counters.computeIfAbsent(rest.substring(0, slash), k -> new long[2]);
                    c[1] += file.entries;
                }
            }
        }
        // MULTIAGENT (docs/tasks/2.2.0/59): THE LIVE-COUNTS FIX. The base-file counts
        // alone LIE on a live folder: the commits sit in the per-fragment commit
        // journals (the un-checkpointed shape — the bases absent or stale), and the
        // inspect answered «records: 0» while the journals held the whole written
        // state — the wrongest possible answer for the memory-store agent. The
        // journal-carried records are counted from the journal files' own texts: the
        // distinct UPSERT ids minus the distinct DELETE ids (the replay-net estimate —
        // the set semantics absorb the re-saves; the deletes subtract). `records`
        // keeps its pinned meaning (the base files only); `journalRecords` + the
        // `estimatedRecords` sum give the agent the honest picture (the IN USE
        // finding already marks the live-folder unreliability).
        for (final Map.Entry<String, long[]> entry : counters.entrySet()) {
            final Map<String, Object> row = new LinkedHashMap<>();
            row.put("class", entry.getKey());
            row.put("records", entry.getValue()[0]);
            row.put("indexEntries", entry.getValue()[1]);
            final long carried = countJournalCarriedRecords(folder, entry.getKey());
            journalRecords.put(entry.getKey(), carried);
            row.put("journalRecords", carried);
            row.put("estimatedRecords", entry.getValue()[0] + carried);
            classes.add(row);
        }
        inspection.put("classes", classes);
        // TME10-12 E12-a (docs/tasks/2.3.0/08): the counters' parity — a class whose
        // records are FEWER than its index entries (the filed shape: records 0,
        // indexEntries N after data/<Class> was removed) is a FINDING of the inspection
        // itself: the report holds both numbers and never compared them, so the damage
        // answered OK while the storage's search handed out missing records.
        final List<String> findings = new ArrayList<>(report.findings);
        for (final Map.Entry<String, long[]> entry : counters.entrySet()) {
            final long records = entry.getValue()[0];
            final long indexEntries = entry.getValue()[1];
            // the engine-owned index infrastructure lands in the counters as pseudo-classes
            // (indexes/XdStorageBTree/, indexes/XdStorageBTreeNode/, the FTS catalogue
            // XdStorageStringTermsCatalogue — its records live under indexes/ only) — they
            // legitimately hold no data records: the RECORDS-GONE parity is domain-classes
            // only, BY THE ENGINE NAMESPACE PREFIX (before this check the catalogue tripped
            // a false RECORDS GONE on EVERY FTS base — the permanent WARNINGS verdict)
            if (entry.getKey().startsWith("XdStorage")) {
                continue;
            }
            if (indexEntries > records && !journalCarried(entry.getKey(), journalRecords)) {
                findings.add("RECORDS GONE: data/" + entry.getKey() + " holds " + records
                        + " record(s) while the indexes hold " + indexEntries + " entries — the records "
                        + "of the class are gone or the index is stale; the search over "
                        + entry.getKey() + " hands out missing records. Restore the records or rebuild "
                        + "the index (docs/tasks/2.3.0/08 E12)");
                if (inspection.get("verdict").equals("OK")) {
                    inspection.put("verdict", "WARNINGS");
                }
            }
        }
        inspection.put("findings", findings);
        return inspection;
    }

    /** The journal-carried records make the base-count comparison inconclusive (MULTIAGENT 59). */
    private static boolean journalCarried(final String className, final Map<String, Long> journalRecords) {
        final Long carried = journalRecords.get(className);
        return carried != null && carried > 0;
    }

    /**
     * MULTIAGENT (docs/tasks/2.2.0/59): counts the RECORD-LEVEL entries the class's
     * commit journals carry — the distinct UPSERT ids minus the distinct DELETE ids
     * (the replay-net estimate; the set semantics absorb the re-saves). The text walk
     * mirrors the journals' own record form ({@code - record: / op: UPSERT|DELETE /
     * id: '…'}); the index journal ({@code index-journal.yaml}) is EXCLUDED (its
     * records are the index entries, not the entity records). Read-only: the files are
     * read, never locked or written.
     *
     * @param folder the storage folder
     * @param className the class directory name under {@code data/}
     * @return the replay-net record estimate the journals carry (0 when none)
     */
    private static long countJournalCarriedRecords(final Path folder, final String className) {
        final Path journalDir = folder.resolve("data").resolve(className).resolve("journal");
        if (!java.nio.file.Files.isDirectory(journalDir)) {
            return 0L;
        }
        final java.util.Set<String> upserts = new java.util.HashSet<>();
        final java.util.Set<String> deletes = new java.util.HashSet<>();
        try (final java.util.stream.Stream<Path> walk = java.nio.file.Files.walk(journalDir)) {
            for (final Path journal : (Iterable<Path>) walk
                    .filter(p -> p.getFileName().toString().endsWith(".yaml"))
                    .filter(p -> !p.getFileName().toString().equals("index-journal.yaml"))
                    .collect(java.util.stream.Collectors.toList())) {
                String op = null;
                for (final String line : java.nio.file.Files.readAllLines(journal,
                        java.nio.charset.StandardCharsets.UTF_8)) {
                    final String trimmed = line.trim();
                    if (trimmed.equals("- record:")) {
                        op = null;   // a new record block resets
                    } else if (trimmed.startsWith("op:")) {
                        op = trimmed.substring(3).trim();
                    } else if (trimmed.startsWith("id:") && op != null) {
                        final String id = unquote(trimmed.substring(3).trim());
                        if ("UPSERT".equals(op)) {
                            upserts.add(id);
                        } else if ("DELETE".equals(op)) {
                            deletes.add(id);
                        }
                        op = null;
                    }
                }
            }
        } catch (final Exception journalWalkFailure) {
            // the read-only inspection never fails on a journal it cannot read — the
            // findings carry the journal's own story; the counter answers what it saw
            return upserts.size() - deletes.size();
        }
        final long net = upserts.size() - deletes.size();
        return Math.max(0L, net);
    }

    private static String unquote(final String value) {
        if (value != null && value.length() >= 2 && value.startsWith("'") && value.endsWith("'")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    /**
     * The JSON export of the inspection (the agent-parseable form).
     *
     * @param folder the storage folder to survey
     * @return the JSON text
     */
    public static String inspectJson(final Path folder) {
        return XdAgentJson.toJson(inspect(folder));
    }

    /**
     * The recovery recipe: every verify finding mapped to the concrete steps (the
     * task-23 matrix classes). THE PLAN, not the execution — the destructive steps stay
     * with the operator (the docs recipe).
     *
     * @param folder the storage folder to diagnose
     * @return the ordered recipe steps (empty when verify is clean)
     */
    public static List<String> recipe(final Path folder) {
        final XdStorageVerifyReport report = XdStorageProvider.verify(folder);
        final List<String> recipe = new ArrayList<>();
        recipe.add("0. Back up the folder first (a plain copy is safe and self-contained).");
        for (final String finding : report.findings) {
            recipe.addAll(stepsFor(finding));
        }
        if (recipe.size() == 1 && report.verdict == XdStorageVerifyReport.Verdict.OK) {
            recipe.clear();   // nothing to do
        }
        return recipe;
    }

    private static List<String> stepsFor(final String finding) {
        final List<String> steps = new ArrayList<>();
        if (finding.startsWith("TRUNCATED") || finding.startsWith("UNREADABLE")) {
            steps.add("The base file " + cut(finding) + " is torn: the open refuses it loudly."
                    + " Restore from a backup, or rebuild the resource from its journal");
        } else if (finding.startsWith("JOURNAL TORN")) {
            steps.add("A journal tail is torn: the open replays the complete batches and discards"
                    + " the tail (the designed lost-tail semantics) — no action required, or restore"
                    + " from a backup if the lost commits matter");
        } else if (finding.startsWith("ORPHANED JOURNAL")) {
            steps.add("An orphaned journal: the open replays it (the crash-litter shape) — no action"
                    + " required; verify after the next clean shutdown");
        } else if (finding.startsWith("COMMIT JOURNAL TORN")) {
            steps.add("The commit marker's own append was interrupted: that transaction never reached"
                    + " its point of no return and is skipped whole at recovery — no action required");
        } else if (finding.startsWith("RECORDED PREFIX")) {
            steps.add("Legacy recorded path spellings: they resolve via the tail cut and migrate on"
                    + " the record's next write — no action required, or run a backupTo copy to rewrite"
                    + " them now");
        } else if (finding.startsWith("REDIRECT SHAPE")) {
            steps.add("A recorded prefix names ANOTHER folder: the values still resolve here, but"
                    + " migrate them (a record write or a backupTo copy) to drop the foreign prefix");
        } else if (finding.startsWith("STALE TMP")) {
            steps.add("Stale .tmp litter: the next open sweeps it — no action required");
        } else if (finding.startsWith("EMPTY FOLDER") || finding.startsWith("NO FORMAT MARKER")) {
            steps.add("Not a storage folder (or a fresh one): check the path");
        } else if (finding.startsWith("IN USE")) {
            steps.add("The folder is LIVE (a storage holds the lock): the results are unreliable —"
                    + " inspect a closed folder or a snapshot copy");
        } else {
            steps.add("Finding: " + cut(finding) + " — see EMBEDDING.md § After a power loss");
        }
        return steps;
    }

    private static String cut(final String finding) {
        final int colon = finding.indexOf(':');
        return colon > 0 ? finding.substring(0, colon) : finding;
    }

    /**
     * The JSON export of a value (the query/load results, an entity) — the
     * agent-parseable form. See {@link XdAgentJson#toJson}.
     *
     * @param value the value to export
     * @return the JSON text
     */
    /**
     * DATACLI 83 (docs/tasks/2.2.0/83): the model metadata the folder carries — the
     * MODEL.yaml parsed into the structured form. The read-only contract honored: no
     * engine open, no locks, no writes. Returns {@code null} when the folder carries
     * no MODEL.yaml — the CLI refuses with the recipe in that case.
     *
     * @param folder the storage folder
     * @return the parsed model descriptor, or {@code null} when absent
     */
    public static Map<String, Object> describe(final Path folder) {
        final Long mtime = readModelMtime(folder);
        final CachedModel cached = DESCRIBE_CACHE.get(folder);
        if (cached != null && java.util.Objects.equals(cached.mtimeMillis, mtime)) {
            return cached.model;
        }
        try {
            final Map<String, Object> model =
                    io.github.xdstorage.model.XdStorageModelDescriptor.describe(folder);
            markMachineryRows(model);
            DESCRIBE_CACHE.put(folder, new CachedModel(model, mtime));
            return model;
        } catch (final java.io.IOException readFailure) {
            // the unreadable model refuses every call — the cache holds no failures
            throw new IllegalStateException("MODEL.yaml exists but cannot be read: "
                    + readFailure.getMessage(), readFailure);
        }
    }

    /** DESCRIBE 2.3.0/65: THE DERIVED-CLASS FLAG — every class row carries
     * {@code machinery: true|false} (the engine's persistence machinery, including the
     * FTS catalogue records: the rebuildable index state, not the application's data).
     * The consumers key on the flag instead of hardcoding the package prefixes; the
     * legacy bases whose MODEL.yaml still lists the machinery rows (written by the
     * older engines) read as {@code machinery: true} — nothing breaks. */
    private static void markMachineryRows(final Map<String, Object> model) {
        if (model == null) {
            return;
        }
        final Object classes = model.get("classes");
        if (!(classes instanceof List)) {
            return;
        }
        for (final Object row : (List<?>) classes) {
            if (!(row instanceof Map)) {
                continue;
            }
            @SuppressWarnings("unchecked")
            final Map<String, Object> r = (Map<String, Object>) row;
            final Object fqcn = r.get("class");
            r.put("machinery",
                    io.github.xdstorage.model.XdStorageModelDescriptor.isMachinery(
                            fqcn == null ? null : String.valueOf(fqcn)));
        }
    }

    // SIDEBATCH 45 (docs/tasks/2.3.0/45): the parsed-model cache — describe() is the
    // write path's per-request re-read (the trust gate's trustedClass calls it on EVERY
    // write, the SIDEPROF profile pinned the share); the cache keys the parsed model
    // by the file mtime: the unchanged file = the SAME instance (the re-read +
    // re-parse share gone), the edit = picked up (the mtime changed). The lifetime
    // = the JVM (the sidecar's). THE SHARED INSTANCE CONTRACT: the returned map is
    // the cache's own — callers treat it as READ-ONLY (the trust gate and the
    // renderers only read it).
    private static final java.util.concurrent.ConcurrentHashMap<Path, CachedModel> DESCRIBE_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** The cache entry: the parsed model (null = the file absent) + the mtime at the
     * read (null = the file absent — the appearing file changes the mtime and
     * invalidates). The mtime mismatch = the invalidation. */
    private static final class CachedModel {

        private final Map<String, Object> model;

        private final Long mtimeMillis;

        private CachedModel(final Map<String, Object> model, final Long mtimeMillis) {
            this.model = model;
            this.mtimeMillis = mtimeMillis;
        }
    }

    /** The MODEL.yaml mtime at the read; null when the file is absent (the cache's
     * absent marker). The mtime granularity = milliseconds — an edit within the
     * same millisecond as the read stays cached until the next invalidation
     * (the sidecar holds the seat; the practical exposure = none, disclosed). */
    private static Long readModelMtime(final Path folder) {
        try {
            return java.nio.file.Files.getLastModifiedTime(folder.resolve(
                    io.github.xdstorage.model.XdStorageModelDescriptor.MODEL_FILE_NAME)).toMillis();
        } catch (final java.io.IOException absent) {
            return null;
        }
    }

    /**
     * DATACLI 83: the RECORDS export — every class's data files read through the
     * engine's own YAML reader (the classpath-free: the records come back as the
     * stored field maps, not the live objects). THE SNAPSHOT SEMANTICS: the folder is
     * read file-by-file with no lock and no engine open — inspect a CLOSED folder or a
     * snapshot copy (the same honesty inspect lives by).
     *
     * @param folder the storage folder
     * @return the export map: folder / snapshot / exportedBy / per-class records
     * @throws java.io.IOException when the data tree cannot be read
     */
    public static Map<String, Object> exportData(final Path folder) throws java.io.IOException {
        final Map<String, Object> export = new LinkedHashMap<>();
        export.put("folder", String.valueOf(folder));
        export.put("snapshot", true);
        export.put("exportedBy", "xdstorage 2.2.0 export-data");
        export.put("note", "a point-in-time snapshot read through the record files - for a live view"
                + " open the storage through the application or take backup first");
        final Path data = folder.resolve("data");
        final List<Map<String, Object>> classes = new ArrayList<>();
        if (Files.isDirectory(data)) {
            try (DirectoryStream<Path> classDirs = Files.newDirectoryStream(data)) {
                final List<Path> sortedDirs = new ArrayList<>();
                for (final Path dir : classDirs) {
                    if (Files.isDirectory(dir)) {
                        sortedDirs.add(dir);
                    }
                }
                java.util.Collections.sort(sortedDirs);
                for (final Path dir : sortedDirs) {
                    classes.add(exportClass(dir));
                }
            }
        }
        export.put("classes", classes);
        return export;
    }

    /**
     * One class's records: the fragment files under data/&lt;Class&gt;/ read through the
     * STRUCTURE-only parser — the class names in the files are never resolved or
     * instantiated (the trust boundary stays load-bearing); the field values come back
     * as the stored scalars and the nested blocks.
     */
    private static Map<String, Object> exportClass(final Path classDir) throws java.io.IOException {
        final Map<String, Object> entry = new LinkedHashMap<>();
        final String simpleName = classDir.getFileName().toString();
        entry.put("class", simpleName);
        final List<Map<String, Object>> records = new ArrayList<>();
        final List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(classDir, simpleName + "-*.yaml")) {
            for (final Path file : stream) {
                files.add(file);
            }
        }
        java.util.Collections.sort(files);
        for (final Path file : files) {
            final String text = new String(Files.readAllBytes(file), java.nio.charset.StandardCharsets.UTF_8);
            final Map<String, Object> parsed = io.github.xdstorage.model.YamlStructureReader.parse(text);
            final Object objectsBlock = parsed.get("objects");
            if (!(objectsBlock instanceof List)) {
                continue;
            }
            for (final Object objectEntry : (List<?>) objectsBlock) {
                if (!(objectEntry instanceof Map)) {
                    continue;
                }
                // the item entry carries the object's body FLATTENED (the `- object:` marker
                // key sits beside the body's own keys) — read the body from the entry itself
                final Map<?, ?> body = (Map<?, ?>) objectEntry;
                final Map<String, Object> item = new LinkedHashMap<>();
                item.put("recordClass", String.valueOf(body.get("class")));
                final Object fieldsBlock = body.get("fields");
                final Map<String, Object> fields = new LinkedHashMap<>();
                if (fieldsBlock instanceof List) {
                    for (final Object fieldEntry : (List<?>) fieldsBlock) {
                        if (!(fieldEntry instanceof Map)) {
                            continue;
                        }
                        final Map<?, ?> field = (Map<?, ?>) fieldEntry;
                        final String fieldName = String.valueOf(field.get("name"));
                        final Object value = field.containsKey("value") ? field.get("value") : "";
                        fields.put(fieldName, value);
                    }
                }
                item.put("fields", fields);
                records.add(item);
            }
        }
        entry.put("records", records.size());
        entry.put("items", records);
        return entry;
    }

    /** readData's checked wrapper — the export converts the storage failures into the runtime form. */
    private static java.util.Collection<io.github.xdstorage.object.XdStorageIdentifiableObject> readRecords(
            final io.github.xdstorage.serialization.IXdStorageObjectsReader reader,
            final java.io.Reader charStream) throws java.io.IOException {
        try {
            return reader.readData(charStream, null);
        } catch (final io.github.xdstorage.exceptions.XdStorageException storageFailure) {
            throw new java.io.IOException("a record file cannot be parsed: "
                    + storageFailure.getMessage(), storageFailure);
        }
    }

    /**
     * The JSON serialization of the store's structured outputs (the inspect maps, the
     * export maps, the models) — the delegate to {@link XdAgentJson#toJson}.
     *
     * @param value the structured value (the maps/lists the agent surfaces return)
     * @return the JSON text
     */
    public static String toJson(final Object value) {
        return XdAgentJson.toJson(value);
    }

    /**
     * The JSON import into an entity instance.
     *
     * @param json  the JSON text of one entity
     * @param clazz the entity class
     * @param <T>   the entity type
     * @return the filled instance
     */
    public static <T> T fromJson(final String json, final Class<T> clazz) {
        return XdAgentJson.fromJson(json, clazz);
    }
}
