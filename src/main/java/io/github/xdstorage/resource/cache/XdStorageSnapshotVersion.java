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
 * F1/F4 (docs/tasks/2.4.0/01, 02): одна закоммиченная версия записи в истории снимков —
 * неизменяемый узел. object == null означает коммит удаления (читатель левее этого
 * сериала видит тело предыдущего узла, правее — отсутствие записи).
 */
public final class XdStorageSnapshotVersion {
    /** The commit serial of this version (the R-45 grid). */
    public final long commitSerial;
    /** The committed body; {@code null} = the delete commit. */
    public final Object object;
    /** The commit moment (the FCW evidence stamp source). */
    public final long commitTimeNano;
    /** The writer's timestart (the legacy timestamp grid). */
    public final long writerTimestart;

    XdStorageSnapshotVersion(final long commitSerial, final Object object,
                             final long commitTimeNano, final long writerTimestart) {
        this.commitSerial = commitSerial;
        this.object = object;
        this.commitTimeNano = commitTimeNano;
        this.writerTimestart = writerTimestart;
    }
}
