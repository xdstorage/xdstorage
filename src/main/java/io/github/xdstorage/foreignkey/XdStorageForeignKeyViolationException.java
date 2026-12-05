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

import io.github.xdstorage.exceptions.XdStorageRuntimeException;

/**
 * FNKEY (docs/tasks/2.1.0/42): a foreign-key invariant violation — the designed,
 * caller-visible commit refusal. Carries the transaction id, the violated relation and
 * the offending object identifiers. Throwing one marks the active transaction
 * rollback-only (the throwing site does that), and the transaction manager propagates
 * this type out of the commit call after compensation — unlike internal commit errors,
 * which are compensated silently.
 */
public class XdStorageForeignKeyViolationException extends XdStorageRuntimeException {

    /** The committing transaction whose invariants broke. */
    private final String transactionId;
    /** The violated relation name (parent class + field + child class). */
    private final String relation;

    /**
     * Builds the violation.
     *
     * @param transactionId the committing transaction whose invariants broke
     * @param relation      the violated relation name (parent class + field + child class)
     * @param message       the detailed violation message (offending identifiers included)
     */
    public XdStorageForeignKeyViolationException(final String transactionId, final String relation, final String
            message) {
        super(message);
        this.transactionId = transactionId;
        this.relation = relation;
    }

    /**
     * The committing transaction whose invariants broke.
     *
     * @return the transaction id
     */
    public String getTransactionId() {
        return transactionId;
    }

    /**
     * The violated relation name.
     *
     * @return the relation descriptor
     */
    public String getRelation() {
        return relation;
    }
}
