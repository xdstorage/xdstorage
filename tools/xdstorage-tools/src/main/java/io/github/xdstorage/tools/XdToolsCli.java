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

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * TOOLS (docs/tasks/2.2.0/16): the operations CLI — the storage operable from pipelines,
 * agents and shells without writing Java. THE SUBCOMMANDS over the same building blocks
 * the facade composes: verify / inspect / export-json / backup / recipe. THE OUTPUT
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
        final List<String> positional = new ArrayList<>();
        for (int i = 1; i < args.length; i++) {
            if ("--json".equals(args[i])) {
                json = true;
            } else {
                positional.add(args[i]);
            }
        }
        try {
            switch (command) {
                case "verify":
                    return verify(positional, json);
                case "inspect":
                    return inspect(positional, json);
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
                case "schema-diff":
                    // the native exit contract (0 no differences / 1 differences /
                    // 2 usage / 3 failure); --json handled inside
                    return XdStorageSchemaDiff.run(positional.toArray(new String[0]), System.out, System.err);
                case "compact":
                    // TOOLSCLI: the uniform contract (2 = usage, 3 = the storage failure)
                    return io.github.xdstorage.tools.Compact.run(positional.toArray(new String[0]));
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
        final Map<String, Object> inspection = XdAgentStore.inspect(folder);
        if (json) {
            System.out.println(io.github.xdstorage.agent.XdAgentJson.toJson(inspection));
        } else {
            System.out.println("verdict: " + inspection.get("verdict"));
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> classes = (List<Map<String, Object>>) inspection.get("classes");
            for (final Map<String, Object> row : classes) {
                System.out.println("  " + row.get("class") + ": records=" + row.get("records")
                        + " indexEntries=" + row.get("indexEntries"));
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

    private Map<String, Object> inspectMap(final Path folder) {
        return XdAgentStore.inspect(folder);
    }

    private static void usage() {
        System.err.println("usage: XdToolsCli <command> [args] [--json]");
        System.err.println("  verify <folder>            the integrity walk (0 = clean, 1 = findings)");
        System.err.println("  inspect <folder>           the read-only survey (no locks, no writes)");
        System.err.println("  export-json <folder> <out> the inspection as a JSON file");
        System.err.println("  backup <src> <dest>        the quiesced self-contained copy");
        System.err.println("  recipe <folder>            the recovery recipe for the detected state");
        System.err.println("  migrate <folder> [flags]   the migration recipe"
                + " (dry-run first; 0 done / 1 work / 3 failure)");
        System.err.println("  schema-diff <a> <b> [--json]  the two-folder comparison (0 = same, 1 = differ);");
        System.err.println("  compact <folder> [name]    force-checkpoint every journal (0 = done, 3 = failed)");
        System.err.println("  generate-wrappers [flags]  the build-time wrapper generation (the FP-3 path)");
    }
}
