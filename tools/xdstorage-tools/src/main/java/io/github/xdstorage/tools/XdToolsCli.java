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
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.XdStorageVerifyReport;
import io.github.xdstorage.agent.XdAgentStore;
import io.github.xdstorage.transaction.IXdStorageTransaction;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * TOOLS (docs/tasks/2.2.0/16): the operations CLI — the storage operable from pipelines,
 * agents and shells without writing Java. THE SUBCOMMANDS over the same building blocks
 * the facade composes: verify / inspect / export-json / backup / recipe — plus the
 * interactive {@link XdShell} (`shell <folder> [--write]`, DBSHELL 14). THE OUTPUT
 * CONTRACT: `--json` = the agent-parseable form; the exit codes 0 = clean, 1 = findings,
 * 2 = usage error.
 *
 * <p>Usage: {@code java -cp xdstorage.jar io.github.xdstorage.tools.XdToolsCli
 * <command> <args> [--json]}. The shaded tools jar = the documented follow-up.</p>
 *
 * <p>Not part of the core interfaces — the tools namespace composes the public entries.</p>
 */
public final class XdToolsCli {

    XdToolsCli() {
    }

    /** The testable entry: returns the exit code (0/1/2). */
    public int run(final String[] args) {
        if (args.length < 1) {
            usage();
            return 2;
        }
        // TOOLSCLI (task 56's publication round): `--help`/`-h`/`help` = the catalog of
        // every subcommand, exit 0 — the FIRST thing an agent runs on an unfamiliar
        // tool; it must succeed, not fall into the unknown-command path.
        final String first = args[0];
        if ("--help".equals(first) || "-h".equals(first) || "help".equals(first)) {
            usage();
            return 0;
        }
        final String command = args[0];
        boolean json = false;
        boolean printPath = false;
        final List<String> positional = new ArrayList<>();
        for (int i = 1; i < args.length; i++) {
            if ("--json".equals(args[i])) {
                json = true;
            } else if ("--print-path".equals(args[i])) {
                // TOOLSERG T-1: the opt-in force of the storage line onto stdout even
                // in --json (the script asked for it — the parse contract is explicit)
                printPath = true;
            } else {
                positional.add(args[i]);
            }
        }
        // THE MCP STDIO EXCEPTION: the `mcp` command's stdout IS the JSON-RPC
        // protocol — any header line corrupts the stream for a strict client
        // (the bridge proxy dies on initialize). The version identity rides in
        // storage_health instead.
        if (!"mcp".equals(command)) {
            printHeaders(positional, json, printPath);
        }
        try {
            switch (command) {
                case "verify":
                    return verify(positional, json);
                case "inspect":
                    return inspect(positional, json);
                case "describe":
                    return describe(positional, json);
                case "import-data":
                    return importData(positional);
                case "fts-rebuild":
                    return ftsRebuild(positional);
                case "paragraph-hash-backfill":
                    return paragraphHashBackfill(positional);
                case "base-init":
                    return baseInit(positional);
                case "export-data":
                    return exportData(positional);
                case "export-json":
                    return exportJson(positional);
                case "backup":
                    return backup(positional);
                case "recipe":
                    return recipe(positional, json);
                case "migrate":
                    // TOOLSCLI (docs/tasks/2.2.0/56): the migration recipe — the native
                    // exit contract (0 done / 1 dry-run work / 2 usage / 3 failure)
                    return XdStorageMigrate.run(positional.toArray(new String[0]), System.out, System.err);
                case "data-diff":
                    // the native exit contract (0 identical / 1 differences / 2 usage / 3 failure); --md inside
                    return XdStorageDataDiff.run(positional.toArray(new String[0]), System.out, System.err);
                case "schema-diff": {
                    // the native exit contract (0 no differences / 1 differences /
                    // 2 usage / 3 failure); --json handled inside — the dispatcher
                    // consumes the flag for the header stream decision, so it is
                    // FORWARDED back (before this line `schema-diff a b --json` via
                    // the CLI never switched to JSON — the flag died in the parse)
                    final List<String> forwarded = new ArrayList<>(positional);
                    if (json) {
                        forwarded.add("--json");
                    }
                    return XdStorageSchemaDiff.run(forwarded.toArray(new String[0]), System.out, System.err);
                }
                case "mcp":
                    // MCPGATE (docs/tasks/2.3.0/26): the Model Context Protocol server over
                    // stdio — the agent runtimes mount the base as the tools. The session
                    // lifetime = the spawned process's (the stdin EOF closes it).
                    return XdMcp.run(positional.toArray(new String[0]));
                case "sidecar":
                    // AGENTSIDECAR (docs/tasks/2.3.0/13): the read-only HTTP surface over
                    // one open storage — the base without Java at the caller's side. The
                    // server blocks this process for its lifetime (the seat holder).
                    return XdSidecar.run(positional.toArray(new String[0]));
                case "shell":
                    // DBSHELL (docs/tasks/2.3.0/14): the interactive shell over ONE open
                    // storage — the read-only default, --write unlocks edit; the native
                    // contract (0 = the clean session, 2 = the usage, 1 = the failure)
                    return XdShell.run(positional.toArray(new String[0]));
                case "compact":
                    // TOOLSCLI: the uniform contract (2 = usage, 3 = the storage failure)
                    return io.github.xdstorage.tools.Compact.run(positional.toArray(new String[0]));
                case "rebuild-index":
                case "verify-index":
                    // E11 (docs/tasks/2.3.0/08): the index operations are CLASS-AWARE —
                    // the entity classes must be on the classpath (the same contract as
                    // generate-wrappers); the engine rebuilds/verifies through its facade
                    return io.github.xdstorage.tools.IndexOps.run(command, positional.toArray(new String[0]));
                case "generate-wrappers":
                    // TOOLSCLI SCOPE AMENDMENT: GenerateWrappers stays in the main jar
                    // (the JRE runtime flow spawns it by classpath); the delegation
                    // works via the engine dependency
                    return io.github.xdstorage.tools.GenerateWrappers.run(positional.toArray(new String[0]));
                default:
                    System.err.println("unknown command: " + command);
                    usage();
                    return 2;
            }
        } catch (final Exception executionFailure) {
            System.err.println(command + " failed: " + executionFailure.getMessage());
            return 1;
        }
    }

    /** The process entry. */
    public static void main(final String[] args) {
        System.exit(new XdToolsCli().run(args));
    }

    /** TOOLSERG T-3 (docs/tasks/2.3.0/11): THE PARITY SUMMARY — the TME9-class
     *  failure (the index misses the records) was discoverable ONLY by the hand
     *  comparison of the two counters; now every class self-reports. THE RULE
     *  (calibrated on the healthy live base): indexEntries == records = ok (the
     *  fully covered tree); indexEntries == 0 = ok (no index-tree files — the
     *  unindexed classes AND the classes whose indexes live in another structure);
     *  0 &lt; indexEntries &lt; records = the MISS (the partial cover); indexEntries
     *  &gt; records = the GHOST (the store's RECORDS GONE finding mirrors it);
     *  journalRecords &gt; 0 = inconclusive (the un-checkpointed delta is not indexed
     *  yet — by design until the checkpoint); the XdStorage* rows = the engine's
     *  own infrastructure, not the user data. Any MISMATCH downgrades the verdict
     *  (the exit 1) — the failure class self-reports. SHARED with the sidecar's
     *  /inspect route (the same enrichment on both surfaces). */
    static Map<String, Object> enrichParity(final Map<String, Object> inspection) {
        String parityVerdict = "ok";
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> rows = (List<Map<String, Object>>) inspection.get("classes");
        if (rows != null) {
            for (final Map<String, Object> row : rows) {
                final String className = String.valueOf(row.get("class"));
                final long records = ((Number) row.get("records")).longValue();
                final long indexEntries = ((Number) row.get("indexEntries")).longValue();
                final long carried = row.get("journalRecords") == null ? 0
                        : ((Number) row.get("journalRecords")).longValue();
                String parity;
                if (className.startsWith("XdStorage")) {
                    parity = "engine";
                } else if (carried > 0) {
                    parity = "inconclusive(journal " + carried + ")";
                } else if (indexEntries == records || indexEntries == 0) {
                    parity = "ok";
                } else {
                    parity = "MISMATCH(" + className + ": records " + records
                            + ", index " + indexEntries + ")";
                    parityVerdict = "MISMATCH";
                }
                row.put("parity", parity);
            }
        }
        inspection.put("parity", parityVerdict);
        if ("MISMATCH".equals(parityVerdict)) {
            @SuppressWarnings("unchecked")
            final List<String> findings = (List<String>) inspection.get("findings");
            findings.add("PARITY MISMATCH: a class carries records its index tree does not "
                    + "cover (or the reverse) — the search hands out missing/stale answers; "
                    + "see the per-class parity field (TME9/TOOLSERG T-3). "
                    + "Heal: verify + rebuild-index.");
            inspection.put("verdict", "PARITY MISMATCH");
        }
        return inspection;
    }

    /** TOOLSERG T-1/T-4 (docs/tasks/2.3.0/11): the version + the storage headers on
     *  every command. Human mode = stdout above the report; {@code --json} = stderr
     *  (the stdout stays machine-parseable); {@code --print-path} forces the storage
     *  line back to stdout (the opt-in parse contract). The jar-vs-engine confusion
     *  and the mixed-folder confusion from the release pipelines both died here. */
    private void printHeaders(final List<String> positional, final boolean json,
                              final boolean printPath) {
        final Package pkg = XdToolsCli.class.getPackage();
        final String tools = pkg == null ? null : pkg.getImplementationVersion();
        final String versions = "tools: " + (tools == null ? "dev" : tools)
                + ", engine: " + io.github.xdstorage.utils.XdStorageVersion.getVersion();
        if (json && !printPath) {
            System.err.println(versions);
        } else {
            System.out.println(versions);
        }
        if (!positional.isEmpty()) {
            final String first = positional.get(0);
            // the path-shaped or existing argument only — a class FQCN
            // (generate-wrappers) is not a storage and must not read as one
            if (first.indexOf('/') >= 0 || java.nio.file.Files.exists(Paths.get(first))) {
                final String storage = "storage: " + Paths.get(first).toAbsolutePath();
                if (json && !printPath) {
                    System.err.println(storage);
                } else {
                    System.out.println(storage);
                }
                // the two-folder verbs (data-diff, schema-diff) — the second base named
                for (int i = 1; i < positional.size(); i++) {
                    final Path other = Paths.get(positional.get(i));
                    if (java.nio.file.Files.isDirectory(other)) {
                        final String line = "compare: " + other.toAbsolutePath();
                        if (json && !printPath) {
                            System.err.println(line);
                        } else {
                            System.out.println(line);
                        }
                    }
                }
            }
        }
    }

    private int verify(final List<String> positional, final boolean json) {
        if (positional.size() != 1) {
            System.err.println("usage: verify <folder> [--json]");
            return 2;
        }
        final XdStorageVerifyReport report = XdStorageProvider.verify(Paths.get(positional.get(0)));
        if (json) {
            System.out.println(io.github.xdstorage.agent.XdAgentJson.toJson(inspectMap(Paths.get(positional
                    .get(0)))));
        } else {
            System.out.println("verdict: " + report.verdict + " (" + report.files.size() + " file(s), "
                    + report.findings.size() + " finding(s))");
            for (final String finding : report.findings) {
                System.out.println("  - " + finding);
            }
        }
        return report.verdict == io.github.xdstorage.XdStorageVerifyReport.Verdict.OK ? 0 : 1;
    }

    private int inspect(final List<String> positional, final boolean json) {
        if (positional.size() != 1) {
            System.err.println("usage: inspect <folder> [--json]");
            return 2;
        }
        final Path folder = Paths.get(positional.get(0));
        final Map<String, Object> inspection = enrichParity(XdAgentStore.inspect(folder));
        if (json) {
            System.out.println(io.github.xdstorage.agent.XdAgentJson.toJson(inspection));
        } else {
            System.out.println("verdict: " + inspection.get("verdict"));
            System.out.println("parity: " + inspection.get("parity"));
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> classes = (List<Map<String, Object>>) inspection.get("classes");
            for (final Map<String, Object> row : classes) {
                System.out.println("  " + row.get("class") + ": records=" + row.get("records")
                        + " indexEntries=" + row.get("indexEntries")
                        + " parity=" + row.get("parity"));
            }
            @SuppressWarnings("unchecked")
            final List<String> findings = (List<String>) inspection.get("findings");
            for (final String finding : findings) {
                System.out.println("  - " + finding);
            }
        }
        return "OK".equals(String.valueOf(inspection.get("verdict"))) ? 0 : 1;
    }

    private int exportJson(final List<String> positional) throws java.io.IOException {
        if (positional.size() != 2) {
            System.err.println("usage: export-json <folder> <out-file>");
            return 2;
        }
        final String json = XdAgentStore.inspectJson(Paths.get(positional.get(0)));
        java.nio.file.Files.write(Paths.get(positional.get(1)),
                json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return 0;
    }

    /** THE PARAGRAPH HASH BACKFILL (the collab kb-paragraph-hash-implementation
     *  slice 3): {@code paragraph-hash-backfill <folder> [--batch=N]} — computes
     *  and persists contentHash for the unhashed DocumentParagraphEntry records
     *  (the legacy shapes upgrade to the collision detector), reporting the
     *  counts. The hashed and the null-body records skip. */
    private int paragraphHashBackfill(final List<String> positional) throws Exception {
        int batch = 50;
        String folder = null;
        for (final String arg : positional) {
            if (arg.startsWith("--batch=")) {
                batch = Integer.parseInt(arg.substring("--batch=".length()));
            } else if (folder == null) {
                folder = arg;
            }
        }
        if (folder == null) {
            System.err.println("usage: paragraph-hash-backfill <folder> [--batch=N]");
            return 2;
        }
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "paragraph-hash-backfill-" + System.nanoTime(), folder, 128,
                io.github.xdstorage.serialization.FilesFormat.YAML);
        try {
            int scanned = 0;
            int backfilled = 0;
            int alreadyHashed = 0;
            int nullBodies = 0;
            IXdStorageTransaction tx = storage.beginTransaction();
            int inBatch = 0;
            for (final io.github.xdstorage.model.DocumentParagraphEntry paragraph
                    : storage.load(io.github.xdstorage.model.DocumentParagraphEntry.class, tx)) {
                scanned++;
                try {
                    if (paragraph.getContentHash() != null) {
                        alreadyHashed++;
                    } else if (paragraph.getBody() == null) {
                        nullBodies++;
                    } else {
                        paragraph.setContentHash(
                                XdParagraphHashGuard.computeHash(paragraph.getBody()));
                        storage.update(paragraph, tx);
                        backfilled++;
                        inBatch++;
                        if (inBatch >= Math.max(1, batch)) {
                            storage.commitTransaction(tx);
                            tx = storage.beginTransaction();
                            inBatch = 0;
                        }
                    }
                } catch (final Exception recordFailure) {
                    // the tolerant walk (the fts-rebuild's 83-AUDIT2 shape): the one
                    // poisoned record abandons ITS batch, the walk continues
                    storage.rollbackTransaction(tx);
                    tx = storage.beginTransaction();
                    inBatch = 0;
                    System.err.println("paragraph-hash-backfill: the record "
                            + paragraph.getId() + " skipped: " + recordFailure.getMessage());
                }
            }
            storage.commitTransaction(tx);
            final Map<String, Object> report = new java.util.LinkedHashMap<>();
            report.put("scanned", scanned);
            report.put("backfilled", backfilled);
            report.put("alreadyHashed", alreadyHashed);
            report.put("nullBodies", nullBodies);
            System.out.println(XdAgentStore.toJson(report));
            return 0;
        } finally {
            storage.shutdown();
        }
    }

    /** THE BASE DECLARATIVE CONTRACT (the owner's order 2026-12-30):
     *  {@code base-init <folder> --purpose "…"} — declares WHAT the base exists
     *  for (the common project's description) and creates the two standard
     *  guides: api-guide (the how-to-work-with-the-API) and collab-protocol
     *  (the roles, the state model OPEN/WIP/DONE/ARCHIVED, the parallel, the
     *  verification discipline). The purpose is REQUIRED — the honest refusal
     *  without it. */
    private int baseInit(final List<String> positional) throws Exception {
        String folder = null;
        String purpose = null;
        for (int i = 0; i < positional.size(); i++) {
            final String arg = positional.get(i);
            if (arg.startsWith("--purpose=")) {
                purpose = arg.substring("--purpose=".length());
            } else if ("--purpose".equals(arg) && i + 1 < positional.size()) {
                purpose = positional.get(++i);   // the flag-with-the-next-arg shape
            } else if (folder == null) {
                folder = arg;
            } else if (purpose == null) {
                // the bare positional purpose (the quoting-friendly shape)
                purpose = arg;
            }
        }
        if (folder == null || purpose == null || purpose.isBlank()
                || purpose.startsWith("--")) {
            System.err.println("usage: base-init <folder> --purpose \"what this base"
                    + " exists for\" — the PURPOSE is required: a base must declare"
                    + " what it exists for");
            return 2;
        }
        final IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "base-init-" + System.nanoTime(), folder, 128,
                io.github.xdstorage.serialization.FilesFormat.YAML);
        try {
            final Map<String, Object> report = XdBaseContract.init(storage, folder, purpose);
            System.out.println(XdAgentStore.toJson(report));
            return 0;
        } catch (final IllegalArgumentException refusal) {
            System.err.println("base-init: " + refusal.getMessage());
            return 2;
        } finally {
            storage.shutdown();
        }
    }

    /** 47 FTS (2026-12-17): {@code fts-rebuild <folder> [--batch=N]} — the bulk
     *  re-embed: the FTS-declaring classes (per the MODEL inventory + the tools'
     *  entities classpath) load fully and update() in batches — the index rebuilds
     *  from the data (the analyzer/tokenizer change migration, the stale-index heal). */
    private int ftsRebuild(final List<String> positional) throws Exception {
        int batch = 50;
        String folder = null;
        for (final String arg : positional) {
            if (arg.startsWith("--batch=")) {
                batch = Integer.parseInt(arg.substring("--batch=".length()));
            } else if (folder == null) {
                folder = arg;
            }
        }
        if (folder == null) {
            System.err.println("usage: fts-rebuild <folder> [--batch=N]");
            return 2;
        }
        final Map<String, Object> model = io.github.xdstorage.agent.XdAgentStore.describe(
                java.nio.file.Paths.get(folder));
        if (model == null) {
            System.err.println("fts-rebuild: no MODEL.yaml in " + folder);
            return 2;
        }
        final List<String> ftsClasses = new ArrayList<>();
        for (final Object entry : castList(model.get("classes"))) {
            final Map<String, Object> declared = (Map<String, Object>) entry;
            final Object fqcn = declared.get("class");
            if (fqcn == null || declared.get("note") != null) {
                continue;   // the unknown-classpath rows
            }
            try {
                final Class<?> cl = Class.forName(fqcn.toString());
                if (!io.github.xdstorage.utils.XdStorageObjectUtils.getClassInfo(cl)
                        .getFtsFields().isEmpty()) {
                    ftsClasses.add(fqcn.toString());
                }
            } catch (final ClassNotFoundException skip) {
                // not on the tools' classpath — the entities must ship in the jar
            }
        }
        if (ftsClasses.isEmpty()) {
            System.out.println("fts-rebuild: no FTS-declaring classes found");
            return 0;
        }
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "fts-rebuild-" + System.nanoTime(), folder, 128,
                io.github.xdstorage.serialization.FilesFormat.YAML);
        try {
            for (final String fqcn : ftsClasses) {
                final Class<?> cl = Class.forName(fqcn);
                final long t0 = System.currentTimeMillis();
                int done = 0;
                int skipped = 0;
                IXdStorageTransaction tx = storage.beginTransaction();
                int inBatch = 0;
                // 83 AUDIT2: THE TOLERANT WALK — a record whose lazy children are
                // broken (the dangling paragraphs of the half-committed writes) used
                // to poison the whole tx (the rollback-only cascade killed the whole
                // rebuild). Now: the per-record failure = SKIP the record loudly,
                // roll back ONLY its poison by abandoning the batch tx and starting
                // a fresh one; the healthy records rebuild on.
                for (final Object record : storage.load(cl, tx)) {
                    try {
                        // THE MIRROR RESYNC (the senior-java live finding 2026-12-28):
                        // the stored searchText mirrors can be STALE — the bodies
                        // restored after the last mirror sync (the paragraph-record
                        // repair path never touches the owning doc's mirror). The
                        // re-embed alone re-indexes the stale text, so the body words
                        // keep missing.
                        //
                        // THE WRAPPER WRITE-THROUGH (the probe round 2026-12-28): the
                        // walk-load hands the generated SimpleWrapper — TWO field
                        // copies live on it. The engine materializes the record into
                        // the wrapper's OWN inherited fields AND the wrapped entity;
                        // the inherited syncSearchText writes this.searchText = the
                        // WRAPPER's copy, but the update serializes through the
                        // delegating getters onto the WRAPPED entity — a wrapper-side
                        // mirror write is LOST at the persist. So: the getter walk
                        // resolves the lazy collections onto the wrapped entity, then
                        // the sync runs on getWrappedObjectOrSameObject(record), where
                        // the write lands on the serialized copy. The classes without
                        // the builder re-embed as-is; a failing builder = the broken
                        // record — propagates to the loud SKIP below.
                        for (final java.lang.reflect.Method getter : cl.getMethods()) {
                            if (getter.getParameterCount() == 0
                                    && getter.getName().startsWith("get")
                                    && getter.getDeclaringClass() != Object.class) {
                                try {
                                    getter.invoke(record);
                                } catch (final Exception ignore) {
                                    // the unreadable getter leaves the field as loaded
                                }
                            }
                        }
                        final Object syncTarget = io.github.xdstorage.utils.XdStorageObjectUtils
                                .getWrappedObjectOrSameObject(record);
                        try {
                            syncTarget.getClass().getMethod("syncSearchText").invoke(syncTarget);
                        } catch (final NoSuchMethodException noMirror) {
                            // the class carries no mirror builder — the plain re-embed
                        }
                        storage.update(record);
                        done++;
                        inBatch++;
                    } catch (final Exception recordFailure) {
                        skipped++;
                        System.out.println("  SKIP (broken record, the FTS entry left as-is): "
                                + recordFailure.getMessage().substring(0, Math.min(120,
                                recordFailure.getMessage().length())));
                        try {
                            storage.rollbackTransaction(tx);
                        } catch (final Exception ignore) {
                            // the tx may already be rollback-only
                        }
                        tx = storage.beginTransaction();
                        inBatch = 0;
                        continue;
                    }
                    if (inBatch >= batch) {
                        storage.commitTransaction(tx);
                        tx = storage.beginTransaction();
                        inBatch = 0;
                        System.out.println("  " + fqcn + ": " + done + " re-embedded...");
                    }
                }
                if (inBatch > 0) {
                    storage.commitTransaction(tx);
                } else {
                    storage.rollbackTransaction(tx);
                }
                if (skipped > 0) {
                    System.out.println("  " + fqcn + ": " + skipped + " broken record(s) SKIPPED"
                            + " — repair them or accept the stale FTS entries for those ids");
                }
                final io.github.xdstorage.fts.XdStorageFullTextStatus status = storage.fullTextStatus(cl);
                System.out.println("fts-rebuild: " + fqcn + " — " + done + " record(s) in "
                        + (System.currentTimeMillis() - t0) / 1000 + "s → " + status.getState()
                        + " documents=" + status.getDocumentCount());
            }
        } finally {
            storage.shutdown();
        }
        return 0;
    }

    /** 47 FTS round (2026-12-17): {@code import-data <folder> <export-json>} — the
     *  record-level restore of an export-data snapshot. The ids are preserved, the
     *  saves ride the engine path (the FTS auto-embeds). The folder must be writable
     *  and NOT open elsewhere (the exclusive lock = the engine's). */
    private int importData(final List<String> positional) throws Exception {
        int batch = 50;
        String jsonFile = null;
        for (final String arg : positional) {
            if (arg.startsWith("--batch=")) {
                batch = Integer.parseInt(arg.substring("--batch=".length()));
            } else if (jsonFile == null && arg.endsWith(".json")) {
                jsonFile = arg;
            }
        }
        if (positional.size() < 2 || jsonFile == null) {
            System.err.println("usage: import-data <folder> <export-json> [--batch=N]");
            return 2;
        }
        final String json = new String(java.nio.file.Files.readAllBytes(
                java.nio.file.Paths.get(jsonFile)), java.nio.charset.StandardCharsets.UTF_8);
        @SuppressWarnings("unchecked")
        final Map<String, Object> export = (Map<String, Object>) io.github.xdstorage.agent.XdAgentJson.parse(json);
        if (export == null || export.get("classes") == null) {
            System.err.println("import-data: the file carries no classes — not an export-data JSON");
            return 2;
        }
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "tools-import-" + System.nanoTime(), positional.get(0), 128,
                io.github.xdstorage.serialization.FilesFormat.YAML);
        try {
            final Map<String, Object> report = XdAgentAccess.importData(storage, positional.get(0), export, batch);
            System.out.println("import-data done: " + report.get("total") + " record(s) — "
                    + report.get("classes") + " failures=" + report.get("failures"));
            // 47 FTS self-check: the saves must have built the trie — the honest
            // per-class verdict right in the import output
            for (final Map<String, Object> clazz : castList(export.get("classes"))) {
                final String className = String.valueOf(clazz.get("class"));
                try {
                    final Class<?> cl = Class.forName(className.contains(".")
                            ? className : "io.github.xdstorage.model." + className);
                    final io.github.xdstorage.fts.XdStorageFullTextStatus status = storage.fullTextStatus(cl);
                    System.out.println("fts: " + className + " → " + status.getState()
                            + " documents=" + status.getDocumentCount()
                            + " fields=" + status.getFields());
                } catch (final Exception statusFailure) {
                    System.out.println("fts: " + className + " → the status failed: "
                            + statusFailure.getMessage());
                }
            }
        } finally {
            storage.shutdown();
        }
        return 0;
    }

    private int backup(final List<String> positional) throws Exception {
        if (positional.size() != 2) {
            System.err.println("usage: backup <src-folder> <dest-folder>");
            return 2;
        }
        // the quiesced-copy contract: open, backupTo (shuts the source down), done
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage(
                "tools-backup-" + System.nanoTime(), positional.get(0), 128,
                io.github.xdstorage.serialization.FilesFormat.YAML);
        storage.backupTo(Paths.get(positional.get(1)));
        System.out.println("backup written: " + positional.get(1));
        return 0;
    }

    private int recipe(final List<String> positional, final boolean json) {
        if (positional.size() != 1) {
            System.err.println("usage: recipe <folder> [--json]");
            return 2;
        }
        final List<String> steps = XdAgentStore.recipe(Paths.get(positional.get(0)));
        if (json) {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("folder", positional.get(0));
            out.put("steps", steps);
            System.out.println(io.github.xdstorage.agent.XdAgentJson.toJson(out));
        } else {
            for (final String step : steps) {
                System.out.println(step);
            }
            if (steps.isEmpty()) {
                System.out.println("the folder verifies clean — no recipe steps");
            }
        }
        return 0;
    }

    /**
     * DATACLI 83: {@code describe <folder> [--json]} — the model metadata the folder
     * carries (MODEL.yaml): the classes, the fields with the types/roles, the enum
     * values, the relations, the indexes, the fragment/id-block notes. Exit 0 = served,
     * 1 = no model in the folder (the recipe printed), 2 = usage.
     */
    private int describe(final List<String> positional, final boolean json) {
        if (positional.size() != 1) {
            System.err.println("usage: describe <folder> [--json]");
            return 2;
        }
        final Path folder = Paths.get(positional.get(0));
        final Map<String, Object> model = XdAgentStore.describe(folder);
        if (model == null) {
            System.err.println("no MODEL.yaml in " + folder + " — the model metadata is written by the engine");
            System.err.println("the recipe: open this folder once with the entity classes on the classpath"
                    + " (the application open or one embedded save) — the engine writes MODEL.yaml at the open;"
                    + " a read-only mount never gains it");
            return 1;
        }
        if (json) {
            System.out.println(io.github.xdstorage.agent.XdAgentJson.toJson(model));
            return 0;
        }
        final Map<String, Object> header = castMap(model.get("model"));
        System.out.println("model: format " + header.get("format") + " by " + header.get("writtenBy"));
        System.out.println("  " + header.get("warning"));
        System.out.println("  layout: " + header.get("layout"));
        System.out.println("  id blocks: " + header.get("idBlocks"));
        final List<Map<String, Object>> classes = castList(model.get("classes"));
        System.out.println("classes: " + classes.size());
        for (final Map<String, Object> clazz : classes) {
            System.out.println("  " + clazz.get("class") + " (" + clazz.get("policy") + ")");
            final List<Map<String, Object>> indexes = castList(clazz.get("indexes"));
            for (final Map<String, Object> index : indexes) {
                System.out.println("    index " + index.get("name") + " on [" + index.get("fields") + "]");
            }
            final List<Map<String, Object>> fields = castList(clazz.get("fields"));
            for (final Map<String, Object> field : fields) {
                final StringBuilder line = new StringBuilder("    ");
                line.append(field.get("name")).append(" : ").append(field.get("type"));
                final List<?> enumValues = castList(field.get("enum"));
                if (enumValues != null && !enumValues.isEmpty()) {
                    line.append(" = ").append(enumValues);
                }
                final String role = String.valueOf(field.get("role"));
                if (!"null".equals(role) && !role.isEmpty()) {
                    line.append("  [").append(role).append("]");
                }
                System.out.println(line);
            }
            final String note = String.valueOf(clazz.get("note"));
            if (!"null".equals(note) && !note.isEmpty()) {
                System.out.println("    note: " + note);
            }
        }
        return 0;
    }

    /**
     * DATACLI 83: {@code export-data <folder> <out>} — the RECORDS as JSON, per class,
     * the fields as stored; a snapshot read (no lock, no engine open). Exit 0 = written,
     * 1 = the read failed, 2 = usage.
     */
    private int exportData(final List<String> positional) throws java.io.IOException {
        if (positional.size() != 2) {
            System.err.println("usage: export-data <folder> <out-file>");
            return 2;
        }
        final Map<String, Object> export = XdAgentStore.exportData(Paths.get(positional.get(0)));
        java.nio.file.Files.write(Paths.get(positional.get(1)),
                io.github.xdstorage.agent.XdAgentJson.toJson(export)
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        int total = 0;
        for (final Map<String, Object> clazz : castList(export.get("classes"))) {
            total += (Integer) clazz.get("records");
        }
        System.out.println("export-data written: " + positional.get(1) + " — " + total + " record(s), "
                + castList(export.get("classes")).size() + " class(es); a snapshot read, not a live view");
        return 0;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(final Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> castList(final Object value) {
        return value != null ? (List<Map<String, Object>>) value : java.util.Collections.EMPTY_LIST;
    }

    private Map<String, Object> inspectMap(final Path folder) {
        return XdAgentStore.inspect(folder);
    }

    private static void usage() {
        System.err.println("usage: XdToolsCli <command> [args] [--json]");
        System.err.println("  every command prints `tools: X, engine: Y` + `storage: <path>`"
                + " (human = stdout; --json = stderr; --print-path forces stdout)");
        System.err.println("  verify <folder>            the integrity walk (0 = clean, 1 = findings)");
        System.err.println("  inspect <folder>           the read-only survey (no locks, no writes)");
        System.err.println("  describe <folder>          the model metadata (MODEL.yaml: the classes, the"
                + " fields, the enums, the relations) - 1 = no model yet");
        System.err.println("  export-data <folder> <out> the RECORDS as JSON (per class, a snapshot read)");
        System.err.println("  import-data <folder> <export-json> the record-level restore"
                + " (the ids preserved, the FTS embeds)");
        System.err.println("  fts-rebuild <folder> [--batch=N] the bulk re-embed of the"
                + " FTS-declaring classes (the analyzer-change migration)");
        System.err.println("  paragraph-hash-backfill <folder> [--batch=N] the content-hash"
                + " backfill for the unhashed paragraphs (the collision detector"
                + " upgrade; the count report)");
        System.err.println("  base-init <folder> --purpose \"…\" the DECLARATIVE CONTRACT:"
                + " the purpose (the required) + the api-guide + the collab-protocol"
                + " (the state model: OPEN/WIP/DONE/ARCHIVED, the roles, the parallel)");
        System.err.println("  export-json <folder> <out> the inspection as a JSON file");
        System.err.println("  backup <src> <dest>        the quiesced self-contained copy");
        System.err.println("  recipe <folder>            the recovery recipe for the detected state");
        System.err.println("  migrate <folder> [flags]   the migration recipe"
                + " (dry-run first; 0 done / 1 work / 3 failure)");
        System.err.println("  data-diff <a> <b> [--md]      the DATA-level diff by id + the field granularity"
                + " (0 = same, 1 = differ);");
        System.err.println("  schema-diff <a> <b> [--json]  the two-folder comparison (0 = same, 1 = differ);");
        System.err.println("  shell [<folder>] [--write] the interactive session over ONE open storage"
                + " (open/status/classes/schema/find/get/count/verify/backup/export,"
                + " edit behind --write; read-only by default)");
        System.err.println("  compact <folder> [name]    force-checkpoint every journal (0 = done, 3 = failed)");
        System.err.println("  generate-wrappers [flags]  the build-time wrapper generation (the FP-3 path)");
        System.err.println("  verify-index <folder> <fqcn> <index>   the records-vs-entries parity (0 = parity,"
                + " 1 = divergences); the entity classes on the classpath required");
        System.err.println("  rebuild-index <folder> <fqcn> <index>  the atomic rebuild from the records"
                + " (0 = done, 3 = failed); the entity classes on the classpath required");
    }
}
