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

package io.github.xdstorage.foreignkey;

/**
 * The object change kind the FK engine's trigger processes.
 */
public enum XdStorageForeignKeyObjectChangeType {

    /** A new object is being saved: its FK pairs register (possibly deferred). */
    INSERT,
    /** An existing object is being updated: pair bookkeeping runs through the parent-update diff. */
    UPDATE,
    /** An object is being deleted: its FK pairs dissolve and the delete waiters resolve. */
    DELETE
}
