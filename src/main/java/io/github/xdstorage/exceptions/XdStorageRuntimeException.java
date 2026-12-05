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

/** The unchecked engine exception: contract violations and hard engine-state failures
 * that the API chose not to declare — calling a shut-down storage, a non-YAML format
 * with journaling, a malformed query (negative LIMIT, a non-{@code Comparable} range
 * comparison), a folder lock or format-marker refusal at open. */
public class XdStorageRuntimeException extends RuntimeException {

    /**
     *
     */
    private static final long serialVersionUID = -4833619775508098085L;

    /** Creates an exception without a message or cause. */
    public XdStorageRuntimeException() {
        super();
    }

    /** Protected constructor for subclasses needing full control (suppression, stack-trace wiring).
     *
     * @param message            the detail message
     * @param cause              the underlying cause
     * @param enableSuppression  whether suppression is enabled
     * @param writableStackTrace whether the stack trace is writable
     */
    protected XdStorageRuntimeException(String message, Throwable cause, boolean enableSuppression, boolean
            writableStackTrace) {
        super(message, cause, enableSuppression, writableStackTrace);
    }

    /** Creates an exception with a message and a cause.
     *
     * @param message the detail message
     * @param cause   the underlying cause
     */
    public XdStorageRuntimeException(String message, Throwable cause) {
        super(XdStorageWrapperGenerationException.withHint(message, cause), cause);
    }

    /** Creates an exception with a message.
     *
     * @param message the detail message
     */
    public XdStorageRuntimeException(String message) {
        super(message);
    }

    /** Creates an exception with a cause.
     *
     * @param cause the underlying cause
     */
    public XdStorageRuntimeException(Throwable cause) {
        super(XdStorageWrapperGenerationException.withHint(cause == null ? null : cause.toString(), cause), cause);
    }
}
