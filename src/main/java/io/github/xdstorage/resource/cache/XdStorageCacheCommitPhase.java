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

package io.github.xdstorage.resource.cache;

/**
 * The phases of the record-level two-phase commit pipeline. Phase-gated components
 * (the FK pair write-set, the internal listeners) observe the phase transitions of a
 * changed record between staging and the actual commit.
 */
public enum XdStorageCacheCommitPhase {

    /** Phase 1: the change is staged and validated; the record's prepare flag is armed. */
    PREPARE_COMMIT,
    /** Phase 2: the change is confirmed for application; the record's perform flag is armed. */
    PERFORM_COMMIT,
    /** The final phase: the change is made permanent and visible. */
    COMMIT
}
