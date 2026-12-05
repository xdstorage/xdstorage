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

package io.github.xdstorage.transaction;

import java.util.function.Consumer;

/**
 * COMMITMARK (docs/tasks/2.2.0/50): the fail-point seam observer for the commit path —
 * an ENGINE-INTERNAL hook (not public API, not persisted config) a test-scope crash
 * harness sets on a child process to halt it at an EXACT seam of a commit in flight.
 * Today's crash harness can only kill a process before or after a whole commit; the
 * seams here make "a crash BETWEEN two appends of one commit" a reproducible state.
 *
 * <p>The hook is a static {@code volatile} consumer, {@code null} in production (the
 * fire sites are two null-checked reads apart — no measurable commit-path cost). A
 * consumer may throw, park, or {@code Runtime.halt()} the process — the seam semantics
 * belong to the test. The seam points cover the commit's full contour:</p>
 * <ul>
 *   <li>{@link Point#BEFORE_FIRST_APPEND} — before the first phase-1 append;</li>
 *   <li>{@link Point#AFTER_RESOURCE_APPEND} — after each resource's phase-1 append
 *       (the event names the resource id — the "between the pair" seams);</li>
 *   <li>{@link Point#BEFORE_COMMIT_MARKER} — after the last append, before the marker;</li>
 *   <li>{@link Point#AFTER_COMMIT_MARKER} — the point of no return passed;</li>
 *   <li>{@link Point#AFTER_PHASE_TWO} — the commit returned.</li>
 * </ul>
 */
public final class XdStorageCommitSeams {

    /** The seam points of {@link XdStorageTransaction#commitInternal}, in commit order. */
    public enum Point {
        /** Before the first journal append of the commit. */
        BEFORE_FIRST_APPEND,
        /** After every resource's phase-1 append, before the commit marker. */
        AFTER_RESOURCE_APPEND,
        /** Before the durable commit marker append. */
        BEFORE_COMMIT_MARKER,
        /** After the durable commit marker append (the point of no return). */
        AFTER_COMMIT_MARKER,
        /** After the phase-2 publish completes. */
        AFTER_PHASE_TWO
    }

    /** One seam crossing: the point, the transaction, and (for the per-append point) the resource id. */
    public static final class Event {
        /** The seam this event marks. */
        public final Point point;
        /** The committing transaction's id. */
        public final String transactionId;
        /** The commit serial the transaction reserved. */
        public final long commitSerial;
        /** The resource id, set for the per-append crossing only. */
        public final String resourceId;

        Event(final Point point, final String transactionId, final long commitSerial, final String resourceId) {
            this.point = point;
            this.transactionId = transactionId;
            this.commitSerial = commitSerial;
            this.resourceId = resourceId;
        }

        @Override
        public String toString() {
            return point + "{tx=" + transactionId + ", serial=" + commitSerial
                    + (resourceId == null ? "" : ", resource=" + resourceId) + "}";
        }
    }

    private static volatile Consumer<Event> hook;

    private XdStorageCommitSeams() {
    }

    /**
     * Installs the seam observer (test scope only). {@code null} clears it.
     *
     * @param observer the consumer fired at every seam crossing, or {@code null}
     */
    public static void setHook(final Consumer<Event> observer) {
        hook = observer;
    }

    /**
     * Fires one seam crossing. Engine-internal: called unconditionally from the commit
     * path; the null-checked volatile read is the only production cost.
     *
     * @param point        the seam being crossed
     * @param transaction  the committing transaction
     * @param resourceId   the resource id for {@link Point#AFTER_RESOURCE_APPEND}, else {@code null}
     */
    public static void fire(final Point point, final XdStorageTransaction transaction, final String resourceId) {
        final Consumer<Event> observer = hook;
        if (observer != null && transaction != null) {
            observer.accept(new Event(point, transaction.getTransactionId(), transaction.getCommitSerial(),
                    resourceId));
        }
    }
}
