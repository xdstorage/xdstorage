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

package io.github.xdstorage.structure.update;

/**
 * The execution outcome of a structure update (migration) script, as reported by the
 * updater and journalled in {@code XdStorageUpdateStructureRecord}.
 *
 * <p>Engine-internal — not part of the public API.</p>
 */
public enum XdStorageUpdateStructureResult {

    /**
     * The script completed: its journal record is persisted, so the structure manager
     * skips it on subsequent structure checks of the class.
     */
    SUCCESSFULLY,

    /**
     * The script failed or has not been executed: no journal record is persisted, so the
     * structure manager stops the update chain and re-runs the script on the next
     * structure check.
     */
    FAILURE;
}
