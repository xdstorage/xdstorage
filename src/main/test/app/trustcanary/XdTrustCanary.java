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

package app.trustcanary;

/**
 * TRUSTBDY2 (docs/tasks/2.2.0/61): the INSTANTIATION CANARY — a classpath class with a
 * public no-arg constructor that counts every instantiation in a static counter. The
 * package is deliberately OUTSIDE {@code io.github.xdstorage.*} (inside it every class
 * is engine-owned and the gate never fires — the AGELIFE-57 pin trap) and OUTSIDE the
 * declared entity packages. The finding's shape: the container blocks' class tokens
 * resolved OUTSIDE the gate — an undeclared class in the token instantiated 50+ times
 * while the read answered OK.
 */
public class XdTrustCanary {

    /** The instantiation counter — never reset; the pins assert on the DELTA. */
    public static final java.util.concurrent.atomic.AtomicInteger CONSTRUCTIONS =
            new java.util.concurrent.atomic.AtomicInteger();

    public XdTrustCanary() {
        CONSTRUCTIONS.incrementAndGet();
    }
}
