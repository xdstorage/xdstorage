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

import javax.tools.SimpleJavaFileObject;
import java.net.URI;

/**
 * In-memory compilation unit: feeds one generated wrapper source string to the system
 * Java compiler as a {@code SOURCE}-kind file object. Engine-internal — not part of
 * the public API.
 */
class XdStorageJavaSourceFromString extends SimpleJavaFileObject {

    /** Fully-qualified class name this compilation unit provides. */
    final String name;

    /** The complete Java source of the class. */
    final String code;

    /**
     * Builds the compilation unit for one generated class.
     *
     * @param name fully-qualified class name of the generated source
     * @param code the complete Java source of the class
     */
    XdStorageJavaSourceFromString(String name, String code) {
        super(URI.create("string:///" + name.replace('.', '/') + Kind.SOURCE.extension), Kind.SOURCE);
        this.name = name;
        this.code = code;
    }

    /**
     * Returns the class name of this compilation unit.
     *
     * @return the fully-qualified class name given at construction
     */
    @Override
    public String getName() {
        return name;
    }

    /**
     * Returns the generated source text.
     *
     * @param ignoreEncodingErrors ignored — the content is already in memory
     * @return the complete generated source
     */
    @Override
    public CharSequence getCharContent(boolean ignoreEncodingErrors) {
        return code;
    }
}
