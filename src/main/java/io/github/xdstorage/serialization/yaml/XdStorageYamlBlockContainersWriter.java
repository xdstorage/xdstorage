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

package io.github.xdstorage.serialization.yaml;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.helpers.IXdStorageSimpleTypeHelper;
import io.github.xdstorage.idgeneration.IXdStorageIdGenerator;
import io.github.xdstorage.services.XdStorageServicesLocator;
import io.github.xdstorage.utils.XdStorageClassInfo;
import io.github.xdstorage.utils.XdStorageObjectIdField;
import io.github.xdstorage.utils.XdStorageObjectUtils;

import java.io.IOException;
import java.util.Collection;
import java.util.Map;

/**
 * Dedicated stateless marshaller for Java collections, maps, arrays and enums. Every
 * element is written as an isolated typed cell — an explicit {@code type:} key plus a
 * scalar or nested {@code value:} block ({@code - item:}, {@code - entry:} with
 * {@code key:}/{@code value:}) — so the reader can restore exact runtime types. Live
 * collections/maps are snapshotted under their monitor before iteration (R-43), so a
 * concurrent mutator cannot tear the write-out with a
 * {@code ConcurrentModificationException}.
 *
 * <p>Thread-safety: all methods are static and stateless, so the class is thread-safe;
 * the caller supplies the shared services and helper. Engine-internal — not part of
 * the public API.</p>
 */
public class XdStorageYamlBlockContainersWriter {

    /**
     * Utility class — no instances.
     */
    public XdStorageYamlBlockContainersWriter() {
    }

    /**
     * Writes a named enum property: an {@code <name>:} block wrapping the enum's
     * {@code class}/{@code value} pair.
     *
     * @param name     the property name to emit as the wrapping block key
     * @param cl       the enum class
     * @param value    the enum constant to persist
     * @param emitter  the YAML output target
     * @throws IOException when the underlying writer fails
     */
    public static void writeEnum(final String name, final Class<?> cl, final Object value, final XdStorageYamlEmitter
            emitter) throws IOException {
        emitter.openBlock(name);
        writeEnumInline(cl, value, emitter);
        emitter.closeBlock();
    }

    /**
     * Writes the enum body itself: an {@code enum:} block with the {@code class} name and
     * the encoded constant {@code value}.
     *
     * @param cl      the enum class
     * @param value   the enum constant to persist
     * @param emitter the YAML output target
     * @throws IOException when the underlying writer fails
     */
    public static void writeEnumInline(final Class<?> cl, final Object value, final XdStorageYamlEmitter emitter) throws
            IOException {
        emitter.openBlock("enum");
        emitter.writeKey("class");
        emitter.writeScalar("'" + cl.getName() + "'");
        emitter.writeKey("value");
        emitter.writeScalar(XdStorageYamlScalar.token(value.toString()));
        emitter.closeBlock();
    }

    /**
     * Writes a named collection property: an {@code <name>:} block wrapping the typed
     * collection body.
     *
     * @param name             the property name to emit as the wrapping block key
     * @param cl               the collection's runtime class
     * @param collection       the collection to persist
     * @param emitter          the YAML output target
     * @param services         the storage services locator (used by nested reference decisions)
     * @param simpleTypeHelper the simple-type SPI used to render scalar item values
     * @param idGenerator      the engine id generator applied to nested engine-managed id fields
     * @throws IOException        when the underlying writer fails
     * @throws XdStorageException when id generation fails for a nested entity
     */
    public static void writeCollection(final String name, final Class<?> cl, final Collection<?> collection,
                                       final XdStorageYamlEmitter emitter,
                                       final XdStorageServicesLocator services,
                                       final IXdStorageSimpleTypeHelper simpleTypeHelper,
                                       final IXdStorageIdGenerator idGenerator) throws IOException, XdStorageException {
        emitter.openBlock(name);
        writeCollectionInline(cl, collection, emitter, services, simpleTypeHelper, idGenerator);
        emitter.closeBlock();
    }

    /**
     * Writes the collection body itself: a {@code collection:} block with the stored
     * {@code class} and one typed {@code - item:} cell per element. The collection is
     * snapshotted under its monitor before iteration (R-43).
     *
     * @param cl               the collection's runtime class
     * @param collection       the collection to persist
     * @param emitter          the YAML output target
     * @param services         the storage services locator (used by nested reference decisions)
     * @param simpleTypeHelper the simple-type SPI used to render scalar item values
     * @param idGenerator      the engine id generator applied to nested engine-managed id fields
     * @throws IOException        when the underlying writer fails
     * @throws XdStorageException when id generation fails for a nested entity
     */
    public static void writeCollectionInline(final Class<?> cl, final Collection<?> collection,
                                             final XdStorageYamlEmitter emitter,
                                             final XdStorageServicesLocator services,
                                             final IXdStorageSimpleTypeHelper simpleTypeHelper,
                                             final IXdStorageIdGenerator idGenerator) throws IOException,
                                                     XdStorageException {
        emitter.openBlock("collection");
        emitter.writeKey("class");
        emitter.writeScalar("'" + cl.getName() + "'");

        // CANYAML (docs/tasks/2.2.0/53): the canonical form wraps the cells in an
        // `items:` block — a sequence at the SAME indent as the sibling `class:` key is
        // invalid YAML (the standard parsers reject it). The reader reads both forms.
        emitter.openBlock("items");

        // R-43 (YAML): снимок под монитором коллекции — итерация по живой LinkedList/ArrayList
        // ноды Б+Дерева рвалась ConcurrentModificationException, когда write-out сериализует
        // ноду, чей guard-tryLock не взялся (нода занята мутатором). Зеркало правила
        // XdStorageDefaultObjectsWriter.writeCollection.
        final Object[] snapshotItems;
        synchronized (collection) {
            snapshotItems = collection.toArray();
        }
        for (final Object item : snapshotItems) {
            // Открываем каноничную объектную ячейку списка СУБД
            emitter.openBlock("- item");
            if (item == null) {
                emitter.writeKey("type");
                emitter.writeScalar("'null'");
                emitter.writeKey("value");
                emitter.writeScalar("null");
            } else {
                // THE WRAPPER-TYPE CANONICALIZATION (2026-12-19, the live KB audit): the
                // lazy children of an AutoSave collection arrive at the writer as the
                // observability wrappers (IdObservableWrapper EXTENDS the entity) — the
                // runtime class written here leaked the io.github.xdstorage.code.*Wrapper
                // spelling into the data's type: fields (437 documents on the live base).
                // The hash-suffixed name resolves only while the entity's shape stays
                // byte-stable — ANY recompile with a shape change orphans every
                // reference-bearing fragment («unreadable base file» on the open).
                // Canonicalize through the unwrap chain: the entity class = the stable
                // name the reader and the schema-diff expect.
                final Object unwrappedItem = XdStorageObjectUtils.getWrappedObjectOrSameObject(item);
                final Class<?> c = (unwrappedItem != null ? unwrappedItem : item).getClass();
                emitter.writeKey("type");
                emitter.writeScalar("'" + c.getName() + "'");

                // Нарезаем контент строго внутрь узла value:
                if (simpleTypeHelper.isSimpleType(c, item)) {
                    emitter.writeKey("value");
                    emitter.writeScalar(XdStorageYamlScalar.token(simpleTypeHelper
                            .simpleTypeToString(item)));
                } else if (c.isEnum()) {
                    emitter.openBlock("value");
                    writeEnumInline(c, item, emitter);
                    emitter.closeBlock();
                } else {
                    emitter.openBlock("value");
                    writeComplexItemInline(c, item, emitter, services, simpleTypeHelper, idGenerator);
                    emitter.closeBlock();
                }
            }
            emitter.closeBlock(); // Закрываем "- item"
        }
        emitter.closeBlock(); // Закрываем "items" (CANYAML)
        emitter.closeBlock(); // Закрываем "collection"
    }

    /**
     * Пишет массив как блок array с типом КОМПОНЕНТА и элементами-ячейками '- item'.
     * Формат зеркален коллекции: читатель восстанавливает массив через Array.newInstance.
     *
     * @param arrayClass       the array's runtime class (the component type is stored, not
     *                         the array type)
     * @param array            the array to persist
     * @param emitter          the YAML output target
     * @param services         the storage services locator (used by nested reference decisions)
     * @param simpleTypeHelper the simple-type SPI used to render scalar item values
     * @param idGenerator      the engine id generator applied to nested engine-managed id fields
     * @throws IOException        when the underlying writer fails
     * @throws XdStorageException when id generation fails for a nested entity
     */
    public static void writeArrayInline(final Class<?> arrayClass, final Object array,
                                        final XdStorageYamlEmitter emitter,
                                        final XdStorageServicesLocator services,
                                        final IXdStorageSimpleTypeHelper simpleTypeHelper,
                                        final IXdStorageIdGenerator idGenerator) throws IOException, XdStorageException
                                                {
        emitter.openBlock("array");
        emitter.writeKey("class");
        emitter.writeScalar("'" + arrayClass.getComponentType().getName() + "'");

        // CANYAML: the cells under the `items:` block (see writeCollectionInline)
        emitter.openBlock("items");

        final int length = java.lang.reflect.Array.getLength(array);
        for (int i = 0; i < length; ++i) {
            final Object item = java.lang.reflect.Array.get(array, i);
            emitter.openBlock("- item");
            if (item == null) {
                emitter.writeKey("type");
                emitter.writeScalar("'null'");
                emitter.writeKey("value");
                emitter.writeScalar("null");
            } else {
                final Class<?> ic = item.getClass();
                emitter.writeKey("type");
                emitter.writeScalar("'" + ic.getName() + "'");
                if (simpleTypeHelper.isSimpleType(ic, item)) {
                    emitter.writeKey("value");
                    emitter.writeScalar(XdStorageYamlScalar.token(simpleTypeHelper
                            .simpleTypeToString(item)));
                } else if (ic.isEnum()) {
                    emitter.openBlock("value");
                    writeEnumInline(ic, item, emitter);
                    emitter.closeBlock();
                } else {
                    emitter.openBlock("value");
                    writeComplexItemInline(ic, item, emitter, services, simpleTypeHelper, idGenerator);
                    emitter.closeBlock();
                }
            }
            emitter.closeBlock(); // Закрываем "- item"
        }
        emitter.closeBlock(); // Закрываем "items" (CANYAML)
        emitter.closeBlock(); // Закрываем "array"
    }

    /**
     * Writes a named map property: an {@code <name>:} block wrapping the typed map body.
     *
     * @param name             the property name to emit as the wrapping block key
     * @param cl               the map's runtime class
     * @param map              the map to persist
     * @param emitter          the YAML output target
     * @param services         the storage services locator (used by nested reference decisions)
     * @param simpleTypeHelper the simple-type SPI used to render scalar key/value values
     * @param idGenerator      the engine id generator applied to nested engine-managed id fields
     * @throws IOException        when the underlying writer fails
     * @throws XdStorageException when id generation fails for a nested entity
     */
    public static void writeMap(final String name, final Class<?> cl, final Map<?, ?> map,
                                final XdStorageYamlEmitter emitter,
                                final XdStorageServicesLocator services,
                                final IXdStorageSimpleTypeHelper simpleTypeHelper,
                                final IXdStorageIdGenerator idGenerator) throws IOException, XdStorageException {
        emitter.openBlock(name);
        writeMapInline(cl, map, emitter, services, simpleTypeHelper, idGenerator);
        emitter.closeBlock();
    }

    /**
     * Writes the map body itself: a {@code map:} block with the stored {@code class} and
     * one {@code - entry:} cell per mapping, each carrying the key and the value as
     * independent typed nodes. The map is snapshotted under its monitor before iteration
     * (R-43).
     *
     * @param cl               the map's runtime class
     * @param map              the map to persist
     * @param emitter          the YAML output target
     * @param services         the storage services locator (used by nested reference decisions)
     * @param simpleTypeHelper the simple-type SPI used to render scalar key/value values
     * @param idGenerator      the engine id generator applied to nested engine-managed id fields
     * @throws IOException        when the underlying writer fails
     * @throws XdStorageException when id generation fails for a nested entity
     */
    public static void writeMapInline(final Class<?> cl, final Map<?, ?> map,
                                      final XdStorageYamlEmitter emitter,
                                      final XdStorageServicesLocator services,
                                      final IXdStorageSimpleTypeHelper simpleTypeHelper,
                                      final IXdStorageIdGenerator idGenerator) throws IOException, XdStorageException {
        emitter.openBlock("map");
        emitter.writeKey("class");
        emitter.writeScalar("'" + cl.getName() + "'");

        // CANYAML: the cells under the `entries:` block (see writeCollectionInline)
        emitter.openBlock("entries");

        // R-43 (YAML): снимок под монитором карты (см. зеркальный комментарий в writeCollectionInline).
        final Map.Entry<?, ?>[] snapshotEntries;
        synchronized (map) {
            snapshotEntries = map.entrySet().toArray(new Map.Entry<?, ?>[0]);
        }
        for (final Map.Entry<?, ?> pair : snapshotEntries) {
            emitter.openBlock("- entry");

            // Выгружаем ключ как полноценную независимую type/value пару
            writeMapComponentNode("key", pair.getKey(), emitter, services, simpleTypeHelper, idGenerator);

            // Выгружаем значение как полноценную независимую type/value пару
            writeMapComponentNode("value", pair.getValue(), emitter, services, simpleTypeHelper, idGenerator);

            emitter.closeBlock(); // Закрываем "- entry"
        }
        emitter.closeBlock(); // Закрываем "entries" (CANYAML)
        emitter.closeBlock(); // Закрываем "map"
    }

    private static void writeMapComponentNode(final String nodeName, final Object item, final XdStorageYamlEmitter
            emitter,
                                              final XdStorageServicesLocator services,
                                              final IXdStorageSimpleTypeHelper simpleTypeHelper,
                                              final IXdStorageIdGenerator idGenerator) throws IOException,
                                                      XdStorageException {
        emitter.openBlock(nodeName);
        if (item == null) {
            emitter.writeKey("type");
            emitter.writeScalar("'null'");
            emitter.writeKey("value");
            emitter.writeScalar("null");
        } else {
            // THE WRAPPER-TYPE CANONICALIZATION (see the item-node twin above): the
            // map values carry the same observability-wrapper runtime classes.
            final Object unwrappedNode = XdStorageObjectUtils.getWrappedObjectOrSameObject(item);
            final Class<?> c = (unwrappedNode != null ? unwrappedNode : item).getClass();
            emitter.writeKey("type");

            if (c == Object.class) {
                emitter.writeScalar("'java.lang.Object'");
                emitter.openBlock("value");
                emitter.openBlock("object");
                emitter.writeKey("class");
                emitter.writeScalar("'java.lang.Object'");
                emitter.closeBlock();
                emitter.closeBlock();
            } else {
                emitter.writeScalar("'" + c.getName() + "'");
                if (simpleTypeHelper.isSimpleType(c, item)) {
                    emitter.writeKey("value");
                    emitter.writeScalar(XdStorageYamlScalar.token(simpleTypeHelper
                            .simpleTypeToString(item)));
                } else if (c.isEnum()) {
                    emitter.openBlock("value");
                    writeEnumInline(c, item, emitter);
                    emitter.closeBlock();
                } else {
                    emitter.openBlock("value");
                    writeComplexItemInline(c, item, emitter, services, simpleTypeHelper, idGenerator);
                    emitter.closeBlock();
                }
            }
        }
        emitter.closeBlock(); // Закрываем nodeName (key или value)
    }

    private static void writeComplexItemInline(final Class<?> c, final Object item, final XdStorageYamlEmitter emitter,
                                               final XdStorageServicesLocator services,
                                               final IXdStorageSimpleTypeHelper simpleTypeHelper,
                                               final IXdStorageIdGenerator idGenerator) throws IOException,
                                                       XdStorageException {
        // PROPTEST (docs/tasks/2.2.0/03): a NESTED CONTAINER as an item is a real shape
        // (List<List<String>>, List<Map<String,String>>, ...): routing it into the object
        // branch wrote 'object: class: ArrayList, fields:' — an EMPTY object block, and the
        // reader restored an empty container (a silent loss of the whole nested content).
        // The reader's readTypedNode already recurses into nested collection/map/array
        // blocks — mirror that recursion on the write side.
        if (item instanceof Collection<?>) {
            writeCollectionInline(c, (Collection<?>) item, emitter, services, simpleTypeHelper, idGenerator);
            return;
        }
        if (item instanceof Map<?, ?>) {
            writeMapInline(c, (Map<?, ?>) item, emitter, services, simpleTypeHelper, idGenerator);
            return;
        }
        if (c.isArray()) {
            writeArrayInline(c, item, emitter, services, simpleTypeHelper, idGenerator);
            return;
        }
        final Class<?> entityClass = XdStorageObjectUtils.getEntityClass(c);
        final XdStorageClassInfo targetClInfo = XdStorageObjectUtils.getClassInfo(entityClass);
        final XdStoragePolicy policy = targetClInfo.getPolicy();

        if (policy == null || policy == XdStoragePolicy.StoreWithParentObject) {
            emitter.openBlock("object");
            XdStorageYamlBlockObjectsWriter.writeObjectData(item, emitter, services, simpleTypeHelper, idGenerator);
            emitter.closeBlock();
        } else {
            final XdStorageObjectIdField targetIdField = targetClInfo.getIdField();
            emitter.openBlock("reference");
            emitter.writeKey("class");
            emitter.writeScalar("'" + entityClass.getName() + "'");
            emitter.writeKey("objectId");
            emitter.writeScalar(XdStorageYamlScalar.token(targetIdField.get(item).toString()));
            emitter.closeBlock();
        }
    }
}
