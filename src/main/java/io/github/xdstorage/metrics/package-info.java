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
 * Operational counters (O-1): one {@link io.github.xdstorage.metrics.XdStorageMetrics}
 * instance per storage (lifecycle/IO counters) plus a JVM-wide anomaly sink
 * ({@code engineEvents()}). Monotonic advisory numbers for dashboards — never part of
 * the storage contract; export (JMX/Micrometer) is the embedder's periodic read of a
 * snapshot.
 */
package io.github.xdstorage.metrics;
