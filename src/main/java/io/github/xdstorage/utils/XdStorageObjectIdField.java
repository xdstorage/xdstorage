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

import io.github.xdstorage.annotations.XdStorageObjectFieldProperties;
import io.github.xdstorage.idgeneration.IXdStorageIdGenerator;
import io.github.xdstorage.idgeneration.XdStorageIdGeneratorType;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * The accessor of an entity's {@code @XdStorageObjectId} field, extending the plain field
 * accessor with the annotation-declared id generation configuration. Immutable after
 * construction and safe to share across threads. Engine-internal — not part of the public API.
 */
public class XdStorageObjectIdField extends XdStorageObjectField {

    /**
     * Binds the id field with its accessors (registry-builder step).
     *
     * @param field the {@code @XdStorageObjectId}-annotated reflection field
     * @param setter the id setter
     * @param getter the id getter
     * @param fieldInfo the shape descriptor built from the field's declared types
     */
    public XdStorageObjectIdField(final Field field, final Method setter, final Method getter, final
            XdStorageObjectFieldInfo fieldInfo) {
        super(field, setter, getter, fieldInfo);
    }

    /**
     * Returns the configured id generator type, {@code CUSTOM_GENERATOR} when the field has no properties annotation.
     *
     * @return the configured id generator type, {@code CUSTOM_GENERATOR} when the field has no properties annotation
     */
    public XdStorageIdGeneratorType getIdGeneratorType() {
        if (field.isAnnotationPresent(XdStorageObjectFieldProperties.class)) {
            return field.getAnnotation(XdStorageObjectFieldProperties.class).idGeneratorType();
        }
        return XdStorageIdGeneratorType.CUSTOM_GENERATOR;
    }

    /**
     * Returns the configured custom id generator class, or {@code null} when the field has no properties annotation.
     *
     * @return the configured custom id generator class, or {@code null} when the field has no properties annotation
     */
    public Class<? extends IXdStorageIdGenerator> getIdGeneratorClass() {
        if (field.isAnnotationPresent(XdStorageObjectFieldProperties.class)) {
            return field.getAnnotation(XdStorageObjectFieldProperties.class).idGeneratorClass();
        }
        return null;
    }

    @Override
    public String toString() {
        return "XdStorageObjectIdField{" +
                "field=" + field.getName() +
                '}';
    }
}
