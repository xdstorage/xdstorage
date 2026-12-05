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

package io.github.xdstorage.utils;

/**
 * Minimal string predicates shared by the engine (a leaner stand-in for the commons-lang
 * equivalents). Stateless and thread-safe. Engine-internal — not part of the public API.
 */
public final class XdStorageStringUtils {

    private XdStorageStringUtils() {
        // do nothing
    }

    /**
     * Tests for a blank string.
     *
     * @param str the string to test, may be {@code null}
     * @return {@code true} when the string is {@code null} or trims to the empty string
     */
    public static boolean isBlank(final String str) {
        return str == null || str.trim().length() == 0;
    }

    /**
     * Tests for an empty string.
     *
     * @param str the string to test, may be {@code null}
     * @return {@code true} when the string is {@code null} or has length 0 (whitespace counts as non-empty)
     */
    public static boolean isEmpty(final String str) { return  str == null || str.isEmpty(); }
}
