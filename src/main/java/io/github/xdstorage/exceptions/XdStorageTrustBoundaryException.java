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

package io.github.xdstorage.exceptions;

/**
 * TRUSTBDY (docs/tasks/2.2.0/37): a data file named a class this application did not
 * declare — the trust boundary's loud, named refusal (the task-02 posture). The message
 * carries the offending class name.
 *
 * <p>Unchecked like its parent, and a different KIND of failure: a security decision, not
 * damage. The resource layer hands it to the caller as the TOP-LEVEL MESSAGE of the CRUD
 * contract's checked exception ({@code XdStorageException} with this refusal as its
 * cause) — never under the "unreadable base file" wording, never with a journal
 * recovery attempted. It does not fly bare: the read-failure handlers that mark a
 * transaction (the search read, RBCAUSE) catch the checked family alone.</p>
 */
public class XdStorageTrustBoundaryException extends XdStorageRuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the refusal.
     *
     * @param message the refusal text naming the offending class
     */
    public XdStorageTrustBoundaryException(final String message) {
        super(message);
    }
}
