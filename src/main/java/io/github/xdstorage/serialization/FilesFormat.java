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

package io.github.xdstorage.serialization;

/**
 * On-disk serialization formats.
 *
 * A2 (2.0.0 API freeze): the {@code JSON} constant was REMOVED — it silently wrote XML
 * content into {@code .json}-named files (the default factory is an XML implementation),
 * which is a data-honesty landmine for embedders. Real JSON support is a demand-driven
 * feature (MASTER-PLAN F-5/Step 4), not an enum constant that lies. A 1.x folder written
 * through the old constant is an XML-format folder with a {@code .json} extension —
 * see the migration recipe in docs/EMBEDDING.md, "Compatibility &amp; support statement".
 */
public enum FilesFormat {
    /** XML content in {@code .xml}-named files (the 1.x-era format; still fully supported). */
    XML,
    /** YAML content (the engine default; the only format commit journaling supports). */
    YAML
}
