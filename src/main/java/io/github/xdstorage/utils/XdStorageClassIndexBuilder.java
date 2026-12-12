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

import io.github.xdstorage.annotations.*;
import io.github.xdstorage.search.XdStorageSearchIndex;
import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.Map;

/**
 * Engine-internal builder of the secondary search indexes declared on an entity class with
 * {@code @XdStorageObjectSearchIndex} (repeatable), including the child-index attachments for
 * {@code @XdStorageObjectChildSearchIndex}-declared nested indexes. Stateless; all lookups go
 * through the class metadata registry, so it is safe to call from any thread. Not part of the
 * public API.
 */
public final class XdStorageClassIndexBuilder {
    private XdStorageClassIndexBuilder() {}

    /**
     * Builds the named search indexes of one entity class from its index annotations. Only
     * simple-typed index fields get field accessors; child indexes attach when the child class
     * declares a matching index name. A class without index annotations yields an empty map.
     *
     * @param cl the entity class annotated with {@code @XdStorageObjectSearchIndex}
     * @param fields the class's scanned fields, by field name (source of the accessors)
     * @return the search indexes by index name (an empty map when none are declared)
     */
    public static Map<String, XdStorageSearchIndex> buildIndexes(final Class<?> cl, final Map<String,
            XdStorageObjectField> fields) {
        // IDXREPT (docs/tasks/2.3.0/23): the guard here was the singular-form fossil —
        // isAnnotationPresent(XdStorageObjectSearchIndex.class) is FALSE for a class
        // declaring ONLY repeated instances (their direct presence is the synthesized
        // CONTAINER annotation; getAnnotation per-type returns null), so a fully
        // repeatable declaration yielded the empty map and the class silently lost
        // every search index. getAnnotationsByType sees through the container — the
        // loop below alone is the truth; no annotations = the empty map.
        final Map<String, XdStorageSearchIndex> indexes = new HashMap<>();
        final XdStorageObjectIdField idField = XdStorageClassMetadataRegistry.getClassIdField(cl);

        for (final XdStorageObjectSearchIndex annotation : cl.getAnnotationsByType(XdStorageObjectSearchIndex.class)) {
            final XdStorageSearchIndex index = new XdStorageSearchIndex(idField, annotation.indexName(), annotation
                    .t());
            // APPASKS A-4: the unique flag rides the annotation per index (the
            // repeated instances carry their own flag through the container).
            index.setUnique(annotation.unique());
            indexes.put(index.getName(), index);

            int i = 0;
            for (final String fieldName : annotation.indexFieldNames()) {
                final XdStorageObjectField field = fields.get(fieldName);
                if (i == 0) { index.setPrimaryField(field); ++i; }
                // SECINDEX (docs/tasks/2.3.0/20): the OWN-FIELD gate admits the enums and
                // the simple-element collections alongside the simple types. The old gate
                // (bare isSimpleType — no isEnum, no Collection) silently dropped the
                // enum/List secondary fields from the index tree: EQUALS/IN answered 0 on
                // the present values, IS_NULL/IS_NOT_NULL inverted (the all-null semantics
                // of the unindexed field), no warning. CHILDGAPS (2.2.0/76) fixed the
                // CHILD-join side the same way; the own-field gate kept the fossil.
                final XdStorageObjectFieldInfo info = field.getFieldInfo();
                final boolean simple = XdStorageObjectUtils.isSimpleType(info.getClazz(), null)
                        || info.getClazz().isEnum();
                final boolean simpleCollection = (info.isCollection() || info.isArray())
                        && info.getValueClass() != null
                        && (XdStorageObjectUtils.isSimpleType(info.getValueClass(), null)
                            || info.getValueClass().isEnum());
                if (simple || simpleCollection) {
                    index.addFieldAccessor(fieldName, field);
                }
            }

            for (final XdStorageObjectChildSearchIndex childAnnotation : annotation.childrenIndexes()) {
                final String fname = childAnnotation.childFieldName();
                final XdStorageObjectField field = fields.get(fname);
                final XdStorageObjectFieldInfo fieldInfo = field.getFieldInfo();
                final String fieldClassIndex = childAnnotation.childClassIndexName();

                if (fieldInfo.isArray() || fieldInfo.isCollection()) {
                    // SRCHCHILD 75: the join attaches for ANY child storage policy — the
                    // old StoreWithParentObject-only gate silently dropped the
                    // independent children (StoreAsClassObjects / StoreAsSingleObject)
                    // from the parent's flattened copy, and the child criterion answered
                    // silently empty forever. attachChildClassIndex itself validates the
                    // declaration (the child class must carry the named index).
                    final Class<?> type = fieldInfo.getValueClass();
                    attachChildClassIndex(fname, cl, type, field, index, fieldClassIndex);
                } else if (fieldInfo.isMap()) {
                    final Type valueType = fieldInfo.getValueClass();
                    if (valueType instanceof Class<?>) {
                        attachChildClassIndex(fname, cl, (Class<?>) valueType, field, index, fieldClassIndex);
                    }
                } else if (!XdStorageObjectUtils.isSimpleType(fieldInfo.getClazz(), null)) {
                    attachChildClassIndex(fname, cl, fieldInfo.getClazz(), field, index, fieldClassIndex);
                }
            }
        }
        return indexes;
    }

    private static void attachChildClassIndex(final String childFieldName, final Class<?> cl, final Class<?> fieldType,
                                              final XdStorageObjectField accessor, final XdStorageSearchIndex index,
                                                      final String childIndexName) {
        final XdStorageObjectIdField idField = XdStorageClassMetadataRegistry.getClassIdField(fieldType);
        for (final XdStorageObjectSearchIndex annotation : fieldType.getAnnotationsByType(XdStorageObjectSearchIndex
                .class)) {
            if (annotation.indexName().equals(childIndexName)) {
                index.addChildIndex(childFieldName, childIndexName);
                index.addChildAccessor(childFieldName, fieldType, accessor);
                index.addChildIdField(fieldType, idField);

                final Map<String, XdStorageObjectField> fields = XdStorageClassMetadataRegistry
                        .getClassFields(fieldType);
                for (final String fieldName : annotation.indexFieldNames()) {
                    final XdStorageObjectField field = fields.get(fieldName);
                    // CHILDGAPS 76: an enum child field joins too — the YAML stores its
                    // constant name (the same shape the primary path indexes), but the
                    // isSimpleType gate (no enums) silently dropped the accessor, so the
                    // flattened copy never carried the status at all and the criterion
                    // answered empty in every form. Scoped to the child attach: the
                    // global isSimpleType predicate keeps its storage-shape contract.
                    final Class<?> fieldClass = field.getFieldInfo().getClazz();
                    if (XdStorageObjectUtils.isSimpleType(fieldClass, null) || fieldClass.isEnum()) {
                        index.addChildFieldAccessor(fieldType, fieldName, field);
                    }
                }
                break;
            }
        }
    }
}
