package taskmgr.core;

import io.github.xdstorage.agent.XdAgentStore;
import taskmgr.json.Json;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The inspection of a data folder, in two layers.
 * <p>
 * The first is the engine's: the lock-free file-level report of the agent facade
 * ({@link XdAgentStore}) — the verdict, the per-class counts, the findings — taken without
 * opening the storage, so it works while the GUI holds the folder, and from a process that has no
 * entity classes at all. It reports counts and findings, never object contents.
 * <p>
 * The second is the application's own: {@linkplain Parity the parity} of the records with the
 * structures built from them — the status index, the project collections, the tag records. The
 * files of an index can be whole while its answers are not (docs/tasks/2.3.0/07), and only a
 * lookup through the open storage sees that. This layer opens the storage, so it runs only when
 * the engine finds the files whole and the folder is free; otherwise the report says that the
 * parity was not checked, and why — never nothing.
 */
public final class Inspector {

    private Inspector() {
    }

    /**
     * Inspects the folder.
     *
     * @param folder the data folder
     * @return the report: {@code folder}, {@code verdict}, {@code formatVersion}, {@code classes},
     *         {@code findings} (the engine's, then the parity's), {@code parity}
     * @see #recipe(Path, TaskManager)
     */
    public static Map<String, Object> inspect(final Path folder) {
        return inspect(folder, null);
    }

    /**
     * Inspects the folder, over a storage that is open already when there is one.
     *
     * @param folder the data folder
     * @param open   a task manager holding the folder open in this process — the shell's, after a
     *               command that opened it — or {@code null}
     * @return the report — see {@link #inspect(Path)}
     */
    public static Map<String, Object> inspect(final Path folder, final TaskManager open) {
        return report(folder.toAbsolutePath().normalize(), open);
    }

    /**
     * The recovery steps for the folder's findings, in order: the engine's for its own, then one
     * per kind of the parity's. Also without leaving the folder changed.
     *
     * @param folder the data folder
     * @return the ordered steps; empty when nothing is found
     */
    public static List<String> recipe(final Path folder) {
        return recipe(folder, null);
    }

    /**
     * The recovery steps — see {@link #recipe(Path)}; a storage open in this process is reused.
     *
     * @param folder the data folder
     * @param open   a task manager holding the folder open in this process, or {@code null}
     * @return the ordered steps; empty when nothing is found
     */
    public static List<String> recipe(final Path folder, final TaskManager open) {
        final Path absolute = folder.toAbsolutePath().normalize();
        final List<String> steps = new ArrayList<>(XdAgentStore.recipe(absolute));
        steps.addAll(ParityRecipe.steps(report(absolute, open)));
        return steps;
    }

    private static Map<String, Object> report(final Path folder, final TaskManager open) {
        final Map<String, Object> report = Json.castMap(Json.plain(XdAgentStore.inspect(folder)));
        report.put("parity", parity(folder, open, report));
        return report;
    }

    /**
     * The application's layer of the report. It starts with what the engine's own counts say
     * ({@link Parity#missingRecords}) — that needs no storage. The rest compares the records with
     * what the lookups serve, and opens the storage for it unless the folder is not there, or the
     * engine reports it damaged: nothing is opened over a damaged folder, and a missing one is
     * never created. So the report says {@code checked: true} with what was counted, or
     * {@code checked: false} with the {@code reason} — and the findings either way. A finding
     * turns the verdict to CORRUPT and joins the engine's.
     */
    private static Map<String, Object> parity(final Path folder, final TaskManager open,
                                              final Map<String, Object> report) {
        final List<Parity.Finding> findings = new ArrayList<>(
                Parity.missingRecords((List<?>) report.getOrDefault("classes", List.of())));
        final Map<String, Object> parity = new LinkedHashMap<>();
        parity.put("checked", Boolean.FALSE);
        final Parity.Report compared;
        if (open != null && !open.isClosed() && open.folder().equals(folder)) {
            compared = open.parity();
        } else if (!Files.isDirectory(folder)) {
            compared = null;
            parity.put("reason", "the folder does not exist");
        } else if ("CORRUPT".equals(report.get("verdict"))) {
            compared = null;
            parity.put("reason", "the engine reports the folder damaged — see the findings; nothing is opened"
                    + " over a damaged folder");
        } else {
            Parity.Report result = null;
            try (TaskManager manager = TaskManager.open(folder)) {
                result = manager.parity();
            } catch (final AppException.InUse e) {
                parity.put("reason", "the folder is open elsewhere — another process, or this one; close it and"
                        + " run inspect again. The file-level report stands");
            } catch (final AppException e) {
                parity.put("reason", "the storage could not be opened: " + e.getMessage());
            }
            compared = result;
        }
        if (compared != null) {
            parity.put("checked", Boolean.TRUE);
            parity.putAll(compared.counts());
            findings.addAll(compared.findings());
        }
        final List<Object> details = new ArrayList<>(findings.size());
        for (final Parity.Finding finding : findings) {
            details.add(finding.json());
        }
        parity.put("findings", details);
        if (!findings.isEmpty()) {
            report.put("verdict", "CORRUPT");
            final List<Object> joined = new ArrayList<>((List<?>) report.getOrDefault("findings", List.of()));
            for (final Parity.Finding finding : findings) {
                joined.add(finding.message());
            }
            report.put("findings", joined);
        }
        return parity;
    }

    /** The steps the parity findings call for — one per kind of finding, in the order met. */
    private static final class ParityRecipe {

        private ParityRecipe() {
        }

        static List<String> steps(final Map<String, Object> report) {
            final List<String> steps = new ArrayList<>();
            final Map<?, ?> parity = (Map<?, ?>) report.get("parity");
            if (!Boolean.TRUE.equals(parity.get("checked"))) {
                return steps;
            }
            final Object found = parity.get("findings");
            for (final Object finding : found == null ? List.of() : (List<?>) found) {
                final String step = stepFor((String) ((Map<?, ?>) finding).get("check"));
                if (!steps.contains(step)) {
                    steps.add(step);
                }
            }
            return steps;
        }

        private static String stepFor(final String check) {
            return switch (check) {
                case "Task.by_status" -> "Index rebuild — the search index Task.by_status does not answer every record"
                        + " (see the findings). The records are intact: `list` without --status reads them all, and"
                        + " every answer that goes through the index is served from the records and says so"
                        + " meanwhile; a write to a record the search does not return is refused (INDEX_GAP)."
                        + " The engine 2.2.0 has no command that rebuilds a search index yet"
                        + " (docs/tasks/2.3.0/07, the old-folder caveat). Until it has one, rebuild the folder from"
                        + " its records, in this order: in a fresh folder `project add NAME -D TEXT` for every"
                        + " project of `project list --json`; `tag add NAME --color COLOR` for every tag of"
                        + " `tag list --json` that has a color; then `add --input` an array of {title,"
                        + " description, status, priority, dueDate, project, tags} built from `list --json` —"
                        + " the ids and the timestamps are issued anew. Finish with `inspect` on the new"
                        + " folder: it must say that the status index agrees.";
                case "Task.status" -> "Records without a status: `edit ID -s STATUS` sets one.";
                case "Task.parent", "Project.tasks" -> "The project relation disagrees with the tasks: a shape no"
                        + " command of this application leaves behind, and the commands expect it whole — keep"
                        + " `inspect --json` of the folder with the report before changing anything in it.";
                case "Task.tagNames" -> "A name on tasks that no tag has: `tag add NAME` creates the tag"
                        + " (a rename that went wrong: `tag list` shows the names that exist).";
                case "Tag.name" -> "Tags that share a name: `tag rename` tells them apart, or `tag rm` removes"
                        + " the spare — from every task that carries the name.";
                case "records" -> "A class without its records: the files of the class are gone. Restore the"
                        + " folder from a copy — a copy of a closed folder is complete. Nothing rebuilds records"
                        + " from an index.";
                default -> "A structure derived from the records disagrees with them (" + check + ") — keep"
                        + " `inspect --json` of the folder with the report.";
            };
        }
    }
}
