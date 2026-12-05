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

package io.github.xdstorage.code;

import io.github.xdstorage.entities.XdStarSystem;

import java.util.HashMap;
import java.util.Map;

public class SimpleCodeGeneratorTest {

    public static void main(String []args) throws io.github.xdstorage.exceptions.XdStorageWrapperGenerationException {
        XdStorageSimpleWrapperClassCodeGenerator generator = new XdStorageSimpleWrapperClassCodeGenerator();

        Map<String, String> codemap = new HashMap<>();
        generator.generate("io.github.xdstorage.code", XdStarSystem.class, codemap);

        codemap.values().stream().forEach(code -> {
            System.out.println(code);
        });
    }
}
