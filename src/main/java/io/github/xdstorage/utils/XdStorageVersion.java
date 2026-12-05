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

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * A2: the library version, surfaced at runtime via {@code XdStorage#getVersion()} and
 * {@code XdStorageProvider#getVersion()}. Single source of truth is the pom
 * {@code <version>}; it reaches the jar as the Maven-filtered {@code /xdstorage.properties}
 * resource. "unknown" is returned when the resource is absent or unfiltered (a classpath
 * assembled without Maven) — a broken version resource must never break opening a storage.
 */
public final class XdStorageVersion {

    private static final String RESOURCE = "/xdstorage.properties";

    private static final Object LOCK = new Object();

    private static volatile String cached;

    private XdStorageVersion() {
    }

    /**
     * The library version, read once from the filtered resource and cached.
     *
     * @return the library version from the filtered {@code /xdstorage.properties} resource,
     *         "unknown" when the resource is absent or unreadable
     */
    public static String getVersion() {
        String v = cached;
        if (v == null) {
            synchronized (LOCK) {
                v = cached;
                if (v == null) {
                    final Properties props = new Properties();
                    try (final InputStream in = XdStorageVersion.class.getResourceAsStream(RESOURCE)) {
                        if (in != null) {
                            props.load(in);
                        }
                    } catch (final IOException e) {
                        // fall through to "unknown"
                    }
                    v = props.getProperty("version", "unknown");
                    cached = v;
                }
            }
        }
        return v;
    }
}
