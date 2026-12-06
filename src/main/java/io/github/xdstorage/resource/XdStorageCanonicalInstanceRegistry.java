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

package io.github.xdstorage.resource;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ФАЗА 3B: реестр канонических инстансов инфраструктуры B+Дерева (деревья/узлы),
 * на один storage (держится в XdStorageServicesLocator, чистится при shutdown).
 *
 * Зачем: ресурсprepare() разбирает файлы с диска в НОВЫЕ инстансы, а писатель мутирует
 * СВОЙ живой граф в памяти — читатель получал parse-копию с заглушками root/firstLeaf
 * вместо канонического графа (двусмысленность инстанций). Реестр делает инстанцию
 * канонической: parse-копия при fillCache УСТУПАЕТ место живому инстансу, если тот
 * зарегистрирован; живой инстанс регистрируется при insert/update (materializeForCache).
 *
 * Удаление записей: только clear() (shutdown ресурса) — удаленные ноды остаются в
 * реестре до конца жизни storage (осознанный компромисс против воскрешения нод при
 * откате удаления и последующем reparse; утечка ограничена числом созданных нод).
 */
public class XdStorageCanonicalInstanceRegistry {

    private final Map<String, Object> instances = new ConcurrentHashMap<>();

    /** Creates an empty registry (one per storage, cleared at shutdown). */
    public XdStorageCanonicalInstanceRegistry() {
    }

    /**
     * Returns the canonical instance registered for the class/id pair, registering the
     * candidate as canonical when none is registered yet.
     *
     * @param clazz     the infrastructure class (tree or node)
     * @param id        the object id of the instance
     * @param candidate the parsed candidate instance
     * @return the canonical instance — the registered one, or {@code candidate} when it
     *         won the registration (also returned as-is for {@code null} arguments)
     */
    public Object adoptOrRegister(final Class<?> clazz, final Object id, final Object candidate) {
        if (clazz == null || id == null || candidate == null) {
            return candidate;
        }
        // TMEFIX 82 E2 (docs/tasks/2.3.0/06): the registry holds only live/full instances
        // (its own contract). The parser's reference stubs arrive as no-arg-constructed
        // instances with only the id field set (YamlBlockObjectsReader.readReference); for
        // the B+tree that means t=0 — the value the tree's own constructor forbids
        // ("Parameter t of BTree cannot be less than or equal to 1"). The R-53 guard in
        // the cache (XdStorageResourceCache.adoptCanonicalInstance) does not cover them:
        // XdStorageBTree is not IXdStorageReferenceMarked — only the node is. A registered
        // stub poisons every later cache-record restore (the loads hand back the t=0
        // tree) and the commit's overlay apply then inserts into it — the first split
        // computes keys.get(t-1) == get(-1): the filed «IndexOutOfBoundsException: Index:
        // -1» (05 E1/E2, the SAME vector the task-manager hit across the board). A live
        // tree always has t >= 2, so the invariant check cannot refuse a real instance.
        if (clazz == io.github.xdstorage.btree.XdStorageBTree.class
                && ((io.github.xdstorage.btree.XdStorageBTree) candidate).getT() <= 1) {
            return candidate;
        }
        return instances.computeIfAbsent(clazz.getName() + "#" + id, k -> candidate);
    }

    /**
     * The canonical instance registered for the class/id pair, if any.
     *
     * @param clazz the infrastructure class (tree or node)
     * @param id    the object id of the instance
     * @return the canonical instance, or {@code null} when none is registered
     */
    public Object get(final Class<?> clazz, final Object id) {
        if (clazz == null || id == null) {
            return null;
        }
        return instances.get(clazz.getName() + "#" + id);
    }

    /**
     * TREEFILE (docs/tasks/2.1.0/41): force-replaces the canonical instance of the class/id
     * pair. The rollback reload of an infrastructure resource re-parses the last-committed
     * file and the fresh parse MUST win over the pre-replace registration — the registered
     * instance carries the rolled-back transaction's un-restorable in-place mutations
     * (prevObject aliases the live instance, so record rollback cannot restore it).
     *
     * @param clazz    the infrastructure class (tree or node)
     * @param id       the object id of the instance
     * @param instance the new canonical instance
     * @return the registered instance (as-is for {@code null} arguments)
     */
    public Object register(final Class<?> clazz, final Object id, final Object instance) {
        if (clazz == null || id == null || instance == null) {
            return instance;
        }
        instances.put(clazz.getName() + "#" + id, instance);
        return instance;
    }

    /**
     * Discards all registrations — called at storage shutdown (entries are otherwise kept
     * for the storage's whole lifetime by design).
     */
    public void clear() {
        instances.clear();
    }

    /**
     * SEARCHREBUILD (docs/tasks/2.2.0/62): drops ONE registration so the next load
     * re-parses and re-adopts a fresh canonical. The references-resource prepare adopts
     * the reference wrappers as canonicals (the references' records and the real trees
     * share the id spelling); the torn-tree recovery must drop the poisoned id_index
     * entry before the next tree load re-parses the REAL tree file.
     *
     * @param clazz the infrastructure class
     * @param id    the object id of the registration to drop
     */
    public void unregister(final Class<?> clazz, final Object id) {
        if (clazz == null || id == null) {
            return;
        }
        instances.remove(clazz.getName() + "#" + id);
    }
}
