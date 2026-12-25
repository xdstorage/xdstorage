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

import io.github.xdstorage.annotations.XdStorageFullTextSearchField;

/**
 * Immutable shape descriptor of one persistence field: the declared class, whether the field is
 * an array, collection or map, and (for parameterized declarations) the map key class and the
 * element/value class. Built by {@code XdStorageClassMetadataRegistry.buildFieldInfo}; safe to
 * share across threads. Engine-internal — not part of the public API.
 */
public class XdStorageObjectFieldInfo {

    private Class<?> clazz;

    private boolean isArray;

    private boolean isCollection;

    private boolean isMap;

    private Class<?> mapKeyClass;

    private Class<?> valueClass;

    private boolean fullTestSearch;

    private String ftsIndexName;

    /** 74 FTSCALE L1: the indexed-prefix limit from
     *  {@code @XdStorageFullTextSearchField#maxChars()} (0 = the unlimited field). */
    private int ftsMaxChars;

    /**
     * Creates the descriptor (registry-builder step).
     *
     * @param clazz        the declared field class
     * @param isArray      {@code true} when the field is array-typed
     * @param isCollection {@code true} when the field is {@code Collection}-typed
     * @param isMap        {@code true} when the field is {@code Map}-typed
     * @param mapKeyClass  the raw class of the map key type, {@code null} for non-map fields
     * @param valueClass   the element/value class (component type for arrays, type argument for
     *                     collections and maps, the declared class otherwise)
     */
    public XdStorageObjectFieldInfo(final Class<?> clazz, final boolean isArray, final boolean isCollection, final
            boolean isMap, final Class<?> mapKeyClass, final Class<?> valueClass) {
        this.clazz = clazz;
        this.isArray = isArray;
        this.isCollection = isCollection;
        this.isMap = isMap;
        this.mapKeyClass = mapKeyClass;
        this.valueClass = valueClass;
    }

    /**
     * Creates the descriptor (registry-builder step).
     *
     * @param clazz        the declared field class
     * @param isArray      {@code true} when the field is array-typed
     * @param isCollection {@code true} when the field is {@code Collection}-typed
     * @param isMap        {@code true} when the field is {@code Map}-typed
     * @param mapKeyClass  the raw class of the map key type, {@code null} for non-map fields
     * @param valueClass   the element/value class (component type for arrays, type argument for
     *                     collections and maps, the declared class otherwise)
     * @param fullTextSearch field annotated {@link XdStorageFullTextSearchField}
     * @param ftsIndexName name of full text search index
     */
    public XdStorageObjectFieldInfo(final Class<?> clazz, final boolean isArray, final boolean isCollection, final
            boolean isMap, final Class<?> mapKeyClass, final Class<?> valueClass, boolean fullTextSearch,
            String ftsIndexName) {
        this.clazz = clazz;
        this.isArray = isArray;
        this.isCollection = isCollection;
        this.isMap = isMap;
        this.mapKeyClass = mapKeyClass;
        this.valueClass = valueClass;
        this.fullTestSearch = fullTextSearch;
        this.ftsIndexName = ftsIndexName;
    }

    /**
     * Returns the declared field class.
     *
     * @return the declared field class
     */
    public Class<?> getClazz() {
        return clazz;
    }

    /**
     * Returns {@code true} when the field is array-typed.
     *
     * @return {@code true} when the field is array-typed
     */
    public boolean isArray() {
        return isArray;
    }

    /**
     * Returns {@code true} when the field is {@code Collection}-typed.
     *
     * @return {@code true} when the field is {@code Collection}-typed
     */
    public boolean isCollection() {
        return isCollection;
    }

    /**
     * Returns {@code true} when the field is {@code Map}-typed.
     *
     * @return {@code true} when the field is {@code Map}-typed
     */
    public boolean isMap() {
        return isMap;
    }

    /**
     * Returns the raw class of the map key type, or {@code null} for non-map fields.
     *
     * @return the raw class of the map key type, or {@code null} for non-map fields
     */
    public Class<?> getMapKeyClass() {
        return mapKeyClass;
    }

    /**
     * Returns the element/value class (component type for arrays, type argument for collections/maps).
     *
     * @return the element/value class (component type for arrays, type argument for collections/maps)
     */
    public Class<?> getValueClass() {
        return valueClass;
    }

    /** Whether the field is the full-text-searchable one (@XdStorageFullTextSearchField).
     *
     * @return the FTS flag
     */
    public boolean isFullTestSearch() {
        return fullTestSearch;
    }

    /** The FTS index name override from the annotation.
     *
     * @return the index name
     */
    public String getFtsIndexName() {
        return ftsIndexName;
    }

    /** 74 FTSCALE L1: the indexed-prefix limit (0 = the unlimited field).
     *
     * @return the max chars
     */
    public int getFtsMaxChars() {
        return ftsMaxChars;
    }

    /** 74 FTSCALE L1: the registry-builder step — the annotation's maxChars.
     *
     * @param ftsMaxChars the indexed-prefix limit
     */
    public void setFtsMaxChars(final int ftsMaxChars) {
        this.ftsMaxChars = ftsMaxChars;
    }

    /** 82 BLOB: the field = a binary large object routed through the blob store. */
    private boolean blob;

    /** 82 BLOB: the blob routing flag.
     *
     * @return the blob flag
     */
    public boolean isBlob() {
        return blob;
    }

    /** 82 BLOB: sets the blob routing flag.
     *
     * @param blob the blob flag
     */
    public void setBlob(final boolean blob) {
        this.blob = blob;
    }

    /** 82 BLOB: the lazy mode — the load leaves the field null and remembers the
     *  hash in the weak registry; materializeBlobs fills the bytes. */
    private boolean blobLazy;

    /** 86 VECTOR: the semantic-search dimensionality (0 = not a vector field).
     *  The vector fields ride the blob routing; findNearest searches them. */
    private int vectorDimensions;

    /** 86 VECTOR: the semantic-search dimensionality (0 = not a vector field).
     *
     * @return the vector dimensionality
     */
    public int getVectorDimensions() {
        return vectorDimensions;
    }

    /** 86 VECTOR: sets the semantic-search dimensionality.
     *
     * @param vectorDimensions the dimensionality
     */
    public void setVectorDimensions(final int vectorDimensions) {
        this.vectorDimensions = vectorDimensions;
    }

    /** 82 BLOB: the lazy mode flag (the load leaves the field null and remembers
     *  the hash; materializeBlobs fills the bytes).
     *
     * @return the lazy flag
     */
    public boolean isBlobLazy() {
        return blobLazy;
    }

    /** 82 BLOB: sets the lazy flag.
     *
     * @param blobLazy the lazy flag
     */
    public void setBlobLazy(final boolean blobLazy) {
        this.blobLazy = blobLazy;
    }

    @Override
    public String toString() {
        return "XdStorageObjectFieldInfo{" +
                "clazz=" + clazz +
                '}';
    }
}
