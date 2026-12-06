package taskmgr.core;

import io.github.xdstorage.agent.XdAgentStore;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * The lock-free view of a data folder, through the engine's agent facade
 * ({@link XdAgentStore}): {@link #inspect(Path)} answers what the folder holds — the verdict, the
 * per-class counts, the findings — without opening the storage, so it works while the GUI holds
 * the folder, and from a process that has no entity classes at all. It reports counts and
 * findings, never object contents: reading tasks is {@code task-manager list --json}.
 */
public final class Inspector {

    private Inspector() {
    }

    /**
     * Inspects the folder.
     *
     * @param folder the data folder
     * @return the report: {@code folder}, {@code verdict}, {@code formatVersion}, {@code classes},
     *         {@code findings}
     */
    public static Map<String, Object> inspect(final Path folder) {
        return XdAgentStore.inspect(folder.toAbsolutePath().normalize());
    }

    /**
     * The recovery steps the engine maps from a folder's findings.
     *
     * @param folder the data folder
     * @return the ordered steps; empty when the verdict is OK
     */
    public static List<String> recipe(final Path folder) {
        return XdAgentStore.recipe(folder.toAbsolutePath().normalize());
    }
}
