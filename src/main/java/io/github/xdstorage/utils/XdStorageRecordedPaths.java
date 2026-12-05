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

package io.github.xdstorage.utils;

/**
 * PORTREL (docs/tasks/2.2.0/52): pure functions over RECORDED resource-id strings — the
 * strings the engine persists (the id-index values, the search record ids) and must
 * resolve to files regardless of which folder spelling was in force when they were
 * written. The storage-relative form is {@code data/… | indexes/… | structure/…} —
 * forward slashes, no folder prefix. A legacy value (any prefix ever recorded: an
 * absolute path, a CWD-anchored relative spelling, a backupTo-rewritten copy path) is
 * resolved by cutting its LAST known root/class boundary and re-anchoring the tail to
 * the open folder — the prefix is discarded untrusted, never compared against anything.
 *
 * <p>The cut is a read-side compat only: values migrate to the storage-relative form
 * lazily, when the record is next written (the JRNLNAME settle discipline); unmigrated
 * values keep resolving through this cut forever.</p>
 *
 * <p>Engine-internal — not part of the public API.</p>
 */
public final class XdStorageRecordedPaths {

    /** The data fragments' directory, storage-relative. */
    public static final String DATA_DIR = "data";

    /** The index resources' directory, storage-relative. */
    public static final String INDEX_DIR = "indexes";

    /** The structure files' directory, storage-relative. */
    public static final String STRUCTURE_DIR = "structure";

    private static final String[] ROOT_DIRS = {DATA_DIR, INDEX_DIR, STRUCTURE_DIR};

    private XdStorageRecordedPaths() {
    }

    /**
     * True when the value is already the storage-relative form — the anchor join is the
     * whole resolution (fast path; the legacy cut never runs).
     *
     * @param value a recorded resource-id string
     * @return whether the value carries no folder prefix
     */
    public static boolean isStorageRelative(final String value) {
        for (final String root : ROOT_DIRS) {
            if (value.startsWith(root + "/")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Cuts the storage-relative tail out of a legacy recorded value: the LAST occurrence
     * of {@code <root>/<simpleName>/} (or {@code <root>/<simpleName>.} for a structure
     * record file). The expected class is always known at the read site, which makes the
     * boundary precise even for exotic folder or identifier spellings.
     *
     * @param recorded   the legacy recorded value (any prefix spelling)
     * @param simpleName the simple name of the class the resource belongs to
     * @return the tail starting at the root dir ({@code data/<Class>/…}), or {@code null}
     *         when no known boundary matches — the caller keeps the value verbatim then
     *         (the legacy literal behavior)
     */
    public static String stripToTail(final String recorded, final String simpleName) {
        if (recorded == null || simpleName == null || simpleName.isEmpty()) {
            return null;
        }
        int cut = -1;
        for (final String root : ROOT_DIRS) {
            final int dir = recorded.lastIndexOf(root + "/" + simpleName + "/");
            if (dir > cut) {
                cut = dir;
            }
            final int file = recorded.lastIndexOf(root + "/" + simpleName + ".");
            if (file > cut) {
                cut = file;
            }
        }
        return cut < 0 ? null : recorded.substring(cut);
    }
}
