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

package io.github.xdstorage.resource.cache;

import io.github.xdstorage.transaction.XdStorageTransaction;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * F1/F4 (docs/tasks/2.4.0/01, 02): РЕЕСТР ВЕРСИЙ СНИМКОВ уровня хранилища — зеркальная
 * (к записным цепочкам) история закоммиченных версий, живущая НЕЗАВИСИМО от жизненного
 * цикла фрагментных кэшей (шрам удаления переживает release/re-anchor фрагмента).
 * Карта (класс, id) → цепочка узлов (новейшие первыми); узлы добавляются ТОЛЬКО в
 * коммите. GC: полка = минимум активных snapshotSerial; хранится голова + якорь
 * (новейший узел на/ниже полки); полная подметка раз в {@link #SWEEP_EVERY} добавлений.
 */
public final class XdStorageSnapshotVersionRegistry {

    /** Создаёт пустой реестр — заполняется коммитами движка. */
    public XdStorageSnapshotVersionRegistry() {
    }

    private static final int SWEEP_EVERY = 64;

    private final ConcurrentHashMap<Class<?>, ConcurrentHashMap<Object, List<XdStorageSnapshotVersion>>>
            versions = new ConcurrentHashMap<>();

    private final AtomicLong appendsSinceSweep = new AtomicLong();

    /** Полная очистка реестра (тесты/выгрузка хранилища). */
    public void clear() {
        versions.clear();
        appendsSinceSweep.set(0);
    }

    /** Добавляет узел в цепочку (класс, id) — новейшим первым.
     *
     * @param cl   the entity class of the record
     * @param id   the record id
     * @param node the committed version node to prepend
     */
    public void append(final Class<?> cl, final Object id, final XdStorageSnapshotVersion node) {
        if (cl == null || id == null || node == null) {
            return;
        }
        versions.computeIfAbsent(cl, key -> new ConcurrentHashMap<>())
                .computeIfAbsent(id, key -> java.util.Collections.synchronizedList(new ArrayList<>()))
                .add(0, node);
        if (appendsSinceSweep.incrementAndGet() >= SWEEP_EVERY) {
            appendsSinceSweep.set(0);
            sweep();
        }
    }

    /** Видимый узел для читателя: новейший с commitSerial ≤ snapshotSerial; null = нет. */
    /** The visible version for the reader: the newest node with commitSerial ≤
     *  readerSerial, or null when the record is not held / born after the snapshot.
     *
     * @param cl           the entity class of the record
     * @param id           the record id
     * @param readerSerial the snapshot serial of the reader
     * @return the visible node, or null when none qualifies
     */
    public XdStorageSnapshotVersion readVisible(final Class<?> cl, final Object id, final long readerSerial) {
        final ConcurrentHashMap<Object, List<XdStorageSnapshotVersion>> perClass = versions.get(cl);
        if (perClass == null) {
            return null;
        }
        final List<XdStorageSnapshotVersion> chain = perClass.get(id);
        if (chain == null) {
            return null;
        }
        synchronized (chain) {
            for (final XdStorageSnapshotVersion node : chain) {
                if (node.commitSerial <= readerSerial) {
                    return node;
                }
            }
        }
        return null;
    }

    /** Есть ли вообще история этой записи (отличает «вычищено» от «не знаю»).
     *
     * @param cl the entity class of the record
     * @param id the record id
     * @return true when the registry holds the record's chain
     */
    /** Есть ли вообще история этой записи в реестре.
     *
     * @param cl the entity class of the record
     * @param id the record id
     * @return true when the chain exists
     */
    public boolean hasEntry(final Class<?> cl, final Object id) {
        final ConcurrentHashMap<Object, List<XdStorageSnapshotVersion>> perClass = versions.get(cl);
        return perClass != null && perClass.containsKey(id);
    }

    /** GC одной цепочки: якорь = новейший узел на/ниже полки; строго старше — мусор.
     *
     * @param cl    the entity class of the record
     * @param id    the record id
     * @param floor the minimum active snapshot serial (the shelf)
     */
    /** GC одной цепочки: якорь = новейший узел на/ниже полки; строго старше — мусор.
     *
     * @param cl    the entity class of the record
     * @param id    the record id
     * @param floor the minimum active snapshot serial (the shelf)
     */
    public void truncateBelow(final Class<?> cl, final Object id, final long floor) {
        final ConcurrentHashMap<Object, List<XdStorageSnapshotVersion>> perClass = versions.get(cl);
        if (perClass == null) {
            return;
        }
        final List<XdStorageSnapshotVersion> chain = perClass.get(id);
        if (chain == null) {
            return;
        }
        synchronized (chain) {
            // список новейшими первыми: якорь = новейший узел на/ниже полки; мусор —
            // строго старше якоря. БАЗА (serial 0, дисковое состояние) НЕПРИКОСНОВЕННА:
            // единственный честный ответ читателю, чей снимок старее всей ин-JVM истории.
            int limit = chain.size();
            if (floor != Long.MAX_VALUE) {
                for (int i = 0; i < limit; i++) {
                    if (chain.get(i).commitSerial < floor) {
                        limit = i + 1;
                        break;
                    }
                }
            } else {
                limit = Math.min(limit, 2);
            }
            final int baseIndex = chain.isEmpty() ? -1
                    : (chain.get(chain.size() - 1).commitSerial == 0 ? chain.size() - 1 : -1);
            if (baseIndex >= 0 && limit < baseIndex + 1) {
                limit = baseIndex + 1;
            }
            if (limit < chain.size()) {
                chain.subList(limit, chain.size()).clear();
            }
            if (chain.isEmpty()) {
                perClass.remove(id, chain);
            }
        }
    }

    /** Полная подметка: полка выше — узлы ниже нее и остывшие цепочки долой. */
    private void sweep() {
        final long floor = XdStorageTransaction.minActiveSnapshotSerial();
        for (final ConcurrentHashMap<Object, List<XdStorageSnapshotVersion>> perClass : versions.values()) {
            for (final java.util.Map.Entry<Object, List<XdStorageSnapshotVersion>> entry : perClass.entrySet()) {
                final List<XdStorageSnapshotVersion> chain = entry.getValue();
                synchronized (chain) {
                    if (chain.isEmpty()) {
                        perClass.remove(entry.getKey(), chain);
                        continue;
                    }
                    int keepTo = chain.size();
                    if (floor != Long.MAX_VALUE) {
                        for (int i = 0; i < chain.size(); i++) {
                            if (chain.get(i).commitSerial < floor) {
                                keepTo = i + 1;
                                break;
                            }
                        }
                    } else {
                        keepTo = Math.min(2, chain.size()); // голова + якорь всегда
                    }
                    // БАЗА (serial 0) неприкосновенна — гарантированный ответ «до истории»
                    final int baseIndex = chain.get(chain.size() - 1).commitSerial == 0
                            ? chain.size() - 1 : -1;
                    if (baseIndex >= 0 && keepTo < baseIndex + 1) {
                        keepTo = baseIndex + 1;
                    }
                    if (keepTo < chain.size()) {
                        chain.subList(keepTo, chain.size()).clear();
                    }
                    if (chain.isEmpty()) {
                        perClass.remove(entry.getKey(), chain);
                    }
                }
            }
        }
    }
}
