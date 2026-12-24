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
 * 33 READERR (docs/tasks/2.3.0/33): the base DECLARES a class (its MODEL.yaml / its
 * data files carry the name) but this JVM cannot load it — the caller's classpath is
 * incomplete. The base is NOT corrupt: the message names the class and the remedy
 * instead of the corruption-looking «invalid state of database» (three debugging
 * rounds were burned on that message before the classpath was checked).
 *
 * <p>EXSURF: a NAMED subtype — it passes through the facade wrap as-is (it IS the
 * bucket), and the resource read paths pass it through their generic damage wraps
 * untouched. The genuine corruption keeps its «invalid state» message — the
 * distinction is pinned by XdStorageReadErrorUxTest.</p>
 */
public class XdStorageClasspathException extends XdStorageRuntimeException {

    private static final long serialVersionUID = 1L;

    /** Builds the classpath failure (the missing/generated-code class).
     *
     * @param message the failure description
     * @param cause   the reflective/compile failure underneath
     */
    public XdStorageClasspathException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
