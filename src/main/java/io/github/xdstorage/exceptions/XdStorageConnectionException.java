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
 * Deprecated — the server-era vocabulary fossil: an embedded store has no connections.
 * Nothing in the engine throws it anymore (the IO failures it used to label are
 * {@link XdStorageException} with the IO message; {@link XdStorageIOException} where the
 * unchecked form fits). Kept compiling for the external catch blocks — they stay
 * dead-correct. Removal in 3.0.0.
 */
@Deprecated
public class XdStorageConnectionException extends XdStorageException {

    /** Creates an exception without a message or cause. */
    public XdStorageConnectionException() {
        super();
    }

    /** Protected constructor for subclasses needing full control (suppression, stack-trace wiring).
     *
     * @param message            the detail message
     * @param cause              the underlying cause
     * @param enableSuppression  whether suppression is enabled
     * @param writableStackTrace whether the stack trace is writable
     */
    protected XdStorageConnectionException(final String message, final Throwable cause, final boolean enableSuppression,
            final boolean writableStackTrace) {
        super(message, cause, enableSuppression, writableStackTrace);
    }

    /** Creates an exception with a message and a cause.
     *
     * @param message the detail message
     * @param cause   the underlying cause
     */
    public XdStorageConnectionException(final String message, final Throwable cause) {
        super(message, cause);
    }

    /** Creates an exception with a message.
     *
     * @param message the detail message
     */
    public XdStorageConnectionException(final String message) {
        super(message);
    }

    /** Creates an exception with a cause.
     *
     * @param cause the underlying cause
     */
    public XdStorageConnectionException(final Throwable cause) {
        super(cause);
    }
}
