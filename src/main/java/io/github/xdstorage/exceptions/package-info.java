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

/**
 * The exception hierarchy: two CHECKED families thrown by the CRUD contract —
 * {@link io.github.xdstorage.exceptions.XdStorageException} (data/contract failure:
 * catch to react to your data) and {@link io.github.xdstorage.exceptions.XdStorageConnectionException}
 * (I/O failure: catch to react to the environment) — and the UNCHECKED
 * {@link io.github.xdstorage.exceptions.XdStorageRuntimeException} for hard contract
 * violations (shut-down storage, format refusal, malformed query).
 *
 * <p>{@link io.github.xdstorage.exceptions.XdStorageReferenceInvisibleException} extends
 * the checked exception but means something softer: a reference invisible in the
 * reader's MVCC snapshot — normal concurrent behavior, not damage.
 *
 * <p>{@link io.github.xdstorage.exceptions.XdStorageTrustBoundaryException} extends the
 * unchecked one and means a security decision: a data file named a class this
 * application did not declare (docs/tasks/2.2.0/37). The caller meets it as the cause of
 * the checked exception whose top-level message is the refusal.
 */
package io.github.xdstorage.exceptions;
