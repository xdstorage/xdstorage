/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.xdstorage.search.fts;

import io.github.xdstorage.utils.XdStorageObjectField;

import java.util.*;

/**
 * The declared full-text search descriptor: everything the engine needs to build
 * FTS postings for one entity class. Built once during class introspection from
 * {@code @XdStorageFullTextSearchField} annotations, then only read by the FTS
 * manager and the engine write path. Not safe for concurrent modification.
 *
 * <p>Engine-internal — not part of the public API.
 *
 * @see io.github.xdstorage.search.XdStorageFullTextSearchManager
 */
public class XdStorageFullTextSearchIndex {

    private final Class<?> clazz;
    private final String annotationName;
    private final List<XdStorageObjectField> ftsFields;

    /**
     * @param clazz the entity class
     * @param annotationName the annotation name (usually "ftx")
     * @param ftsFields the list of FTS-declared fields (from the annotation)
     */
    public XdStorageFullTextSearchIndex(Class<?> clazz, String annotationName, List<XdStorageObjectField> ftsFields) {
        this.clazz = clazz;
        this.annotationName = annotationName;
        this.ftsFields = Collections.unmodifiableList(new ArrayList<>(ftsFields));
    }

    public Class<?> getClazz() {
        return clazz;
    }

    public String getAnnotationName() {
        return annotationName;
    }

    public List<XdStorageObjectField> getFtsFields() {
        return ftsFields;
    }

    public boolean isEmpty() {
        return ftsFields == null || ftsFields.isEmpty();
    }

    @Override
    public String toString() {
        return "XdStorageFullTextSearchIndex{" +
                "clazz=" + clazz.getSimpleName() +
                ", annotation='" + annotationName + "'" +
                ", fields=" + ftsFields.size() +
                "}";
    }
}
