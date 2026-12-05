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

package io.github.xdstorage.foreignkey.policies.hash.ParentSingleObjectChildSingleObject;

import io.github.xdstorage.entities.foreignkeys.policies.hash.ParentSingleObjectChildSingleObject
        .HashPolicyParentSingleObjectChildSingleObject;
import io.github.xdstorage.entities.foreignkeys.policies.hash.ParentSingleObjectChildSingleObject
        .HashPolicyChildSingleObject;
import io.github.xdstorage.exceptions.XdStorageRuntimeException;
import io.github.xdstorage.foreignkey.index.hash.AbstractForeignKeyBaseSpecificationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FK policy test: Parent=StoreAsSingleObject, Child=StoreAsSingleObject (Hash).
 * Tests all required scenarios:
 * 1. Children in different collections (Set, Map values, array)
 * 2. Children are inserted (FK veto for orphan children)
 * 3. Children are deleted (FK veto for orphaned parent reference)
 * 4. Parent is updated (part of children are deleted, part inserted)
 * 5. Database generated identifiers (auto-generated, FK resolved at commit)
 * 6. Manual identifiers (pre-set IDs, pending-registry validation at phase-1)
 */
@DisplayName("FK Store Policies (Hash): Parent=SingleObject, Child=SingleObject")
public class PolicyParentSingleObjectChildSingleObjectHashTest extends AbstractForeignKeyBaseSpecificationTest {

    @Test
    @DisplayName("1a. Вставка родителя с детьми в Set — Успешный коммит")
    void testSetInsertParentWithChildrenSuccess() throws Exception {
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject parent = new HashPolicyParentSingleObjectChildSingleObject();
        parent.setChildren(new HashSet<>());
        HashPolicyChildSingleObject child1 = new HashPolicyChildSingleObject(); child1.setParent(parent); parent
                .addChild(child1);
        HashPolicyChildSingleObject child2 = new HashPolicyChildSingleObject(); child2.setParent(parent); parent
                .addChild(child2);
        storage.save(parent);
        assertDoesNotThrow(() -> storage.commitTransaction(tx));
        assertNotNull(parent.getId());
    }

    @Test
    @DisplayName("1b. Вставка только детей в Set без родителя — Исключение")
    void testSetInsertChildrenOnlyWithoutParentThrows() throws Exception {
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject parent = new HashPolicyParentSingleObjectChildSingleObject();
        parent.setChildren(new HashSet<>());
        HashPolicyChildSingleObject child1 = new HashPolicyChildSingleObject(); child1.setParent(parent); parent
                .addChild(child1);
        HashPolicyChildSingleObject child2 = new HashPolicyChildSingleObject(); child2.setParent(parent); parent
                .addChild(child2);
        storage.save(child1);
        storage.save(child2);
        assertThrows(XdStorageRuntimeException.class, () -> storage.commitTransaction(tx));
    }

    @Test
    @DisplayName("1c. Вставка Map values — Успешный коммит")
    void testMapValuesInsertParentWithChildrenSuccess() throws Exception {
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject parent = new HashPolicyParentSingleObjectChildSingleObject();
        Map<String, HashPolicyChildSingleObject> childMap = new HashMap<>();
        HashPolicyChildSingleObject child1 = new HashPolicyChildSingleObject(); child1.setParent(parent);
        HashPolicyChildSingleObject child2 = new HashPolicyChildSingleObject(); child2.setParent(parent);
        childMap.put("key1", child1);
        childMap.put("key2", child2);
        parent.setChildren(new ArrayList<>(childMap.values()));
        storage.save(parent);
        assertDoesNotThrow(() -> storage.commitTransaction(tx));
    }

    @Test
    @DisplayName("1d. Вставка через array — Успешный коммит")
    void testArrayInsertParentWithChildrenSuccess() throws Exception {
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject parent = new HashPolicyParentSingleObjectChildSingleObject();
        HashPolicyChildSingleObject child1 = new HashPolicyChildSingleObject(); child1.setParent(parent);
        HashPolicyChildSingleObject child2 = new HashPolicyChildSingleObject(); child2.setParent(parent);
        parent.setChildren(new ArrayList<>(Arrays.asList(child1, child2)));
        storage.save(parent);
        assertDoesNotThrow(() -> storage.commitTransaction(tx));
    }

    @Test
    @DisplayName("2a. Вставка только родителя — Успешный коммит")
    void testInsertParentOnlySuccess() throws Exception {
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject parent = new HashPolicyParentSingleObjectChildSingleObject();
        parent.setChildren(new HashSet<>());
        storage.save(parent);
        assertDoesNotThrow(() -> storage.commitTransaction(tx));
        assertNotNull(parent.getId());
    }

    @Test
    @DisplayName("2b. Вставка child1 без родителя — Исключение (родитель не сохранён)")
    void testInsertChildWithoutParentThrows() throws Exception {
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject parent = new HashPolicyParentSingleObjectChildSingleObject();
        HashPolicyChildSingleObject child1 = new HashPolicyChildSingleObject(); child1.setParent(parent);
        storage.save(child1);
        assertThrows(XdStorageRuntimeException.class, () -> storage.commitTransaction(tx));
    }

    @Test
    @DisplayName("3a. Удаление родителя с детьми — Ошибка")
    void testDeleteParentAloneThrows() throws Exception {
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject parent = new HashPolicyParentSingleObjectChildSingleObject();
        parent.setChildren(new HashSet<>());
        HashPolicyChildSingleObject child1 = new HashPolicyChildSingleObject(); child1.setParent(parent); parent
                .addChild(child1);
        HashPolicyChildSingleObject child2 = new HashPolicyChildSingleObject(); child2.setParent(parent); parent
                .addChild(child2);
        storage.save(parent);
        storage.commitTransaction(tx);
        Long parentId = parent.getId();
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject loaded = storage
                .load(HashPolicyParentSingleObjectChildSingleObject.class, parentId);
        storage.delete(loaded);
        assertThrows(XdStorageRuntimeException.class, () -> storage.commitTransaction(tx));
    }

    @Test
    @DisplayName("3b. Удаление одного ребенка с обновлением родителя — Успешно")
    void testDeleteOneChildAndUpdateParentSuccess() throws Exception {
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject parent = new HashPolicyParentSingleObjectChildSingleObject();
        parent.setChildren(new HashSet<>());
        HashPolicyChildSingleObject child1 = new HashPolicyChildSingleObject(); child1.setParent(parent); parent
                .addChild(child1);
        HashPolicyChildSingleObject child2 = new HashPolicyChildSingleObject(); child2.setParent(parent); parent
                .addChild(child2);
        storage.save(parent);
        storage.commitTransaction(tx);
        Long parentId = parent.getId(), child1Id = child1.getId();
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject loadedParent = storage
                .load(HashPolicyParentSingleObjectChildSingleObject.class, parentId);
        HashPolicyChildSingleObject loadedChild1 = storage.load(HashPolicyChildSingleObject.class, child1Id);
        loadedParent.getChildren().remove(loadedChild1);
        storage.update(loadedParent);
        storage.delete(loadedChild1);
        assertDoesNotThrow(() -> storage.commitTransaction(tx));
    }

    @Test
    @DisplayName("3c. Удаление ребенка БЕЗ обновления — Ошибка")
    void testDeleteChildWithoutParentUpdateThrows() throws Exception {
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject parent = new HashPolicyParentSingleObjectChildSingleObject();
        parent.setChildren(new HashSet<>());
        HashPolicyChildSingleObject child1 = new HashPolicyChildSingleObject(); child1.setParent(parent); parent
                .addChild(child1);
        HashPolicyChildSingleObject child2 = new HashPolicyChildSingleObject(); child2.setParent(parent); parent
                .addChild(child2);
        storage.save(parent);
        storage.commitTransaction(tx);
        Long child1Id = child1.getId();
        tx = storage.beginTransaction();
        HashPolicyChildSingleObject loadedChild1 = storage.load(HashPolicyChildSingleObject.class, child1Id);
        storage.delete(loadedChild1);
        assertThrows(XdStorageRuntimeException.class, () -> storage.commitTransaction(tx));
    }

    @Test
    @DisplayName("4a. Обновление родителя: удалить child1, вставить child3 — Успешно")
    void testUpdateParentRemoveOneInsertOneSuccess() throws Exception {
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject parent = new HashPolicyParentSingleObjectChildSingleObject();
        parent.setChildren(new HashSet<>());
        HashPolicyChildSingleObject child1 = new HashPolicyChildSingleObject(); child1.setParent(parent); parent
                .addChild(child1);
        HashPolicyChildSingleObject child2 = new HashPolicyChildSingleObject(); child2.setParent(parent); parent
                .addChild(child2);
        storage.save(parent);
        storage.commitTransaction(tx);
        Long parentId = parent.getId(), child1Id = child1.getId();
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject loadedParent = storage
                .load(HashPolicyParentSingleObjectChildSingleObject.class, parentId);
        HashPolicyChildSingleObject loadedChild1 = storage.load(HashPolicyChildSingleObject.class, child1Id);
        loadedParent.getChildren().remove(loadedChild1);
        HashPolicyChildSingleObject child3 = new HashPolicyChildSingleObject(); child3.setParent(loadedParent);
        loadedParent.addChild(child3);
        storage.update(loadedParent);
        storage.delete(loadedChild1);
        assertDoesNotThrow(() -> storage.commitTransaction(tx));
    }

    @Test
    @DisplayName("4b. Обновление родителя: удалить child1, вставить child3 — Успешно (Rule 4: удаление из коллекции " +
            "≠ delete, child survives independently)")
    void testUpdateParentRemoveOneInsertOneNoDeleteSuccess() throws Exception {
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject parent = new HashPolicyParentSingleObjectChildSingleObject();
        parent.setChildren(new HashSet<>());
        HashPolicyChildSingleObject child1 = new HashPolicyChildSingleObject(); child1.setParent(parent); parent
                .addChild(child1);
        HashPolicyChildSingleObject child2 = new HashPolicyChildSingleObject(); child2.setParent(parent); parent
                .addChild(child2);
        storage.save(parent);
        storage.commitTransaction(tx);
        Long parentId = parent.getId(), child1Id = child1.getId();
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject loadedParent = storage
                .load(HashPolicyParentSingleObjectChildSingleObject.class, parentId);
        HashPolicyChildSingleObject loadedChild1 = storage.load(HashPolicyChildSingleObject.class, child1Id);
        loadedParent.getChildren().remove(loadedChild1);
        HashPolicyChildSingleObject child3 = new HashPolicyChildSingleObject(); child3.setParent(loadedParent);
        loadedParent.addChild(child3);
        storage.update(loadedParent);
        // Rule 4: removal from collection ≠ object delete. child1 survives independently.
        assertDoesNotThrow(() -> storage.commitTransaction(tx));
    }

    @Test
    @DisplayName("5a. Auto-ID: parent saved first, children get IDs later — Успешно")
    void testAutoIdParentFirstChildrenLaterSuccess() throws Exception {
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject parent = new HashPolicyParentSingleObjectChildSingleObject();
        HashPolicyChildSingleObject child1 = new HashPolicyChildSingleObject(); child1.setParent(parent);
        storage.save(parent);
        storage.commitTransaction(tx);
        Long parentId = parent.getId();

        tx = storage.beginTransaction();
        HashPolicyChildSingleObject savedChild1 = storage.load(HashPolicyChildSingleObject.class, parentId);
        storage.save(child1);
        assertDoesNotThrow(() -> storage.commitTransaction(tx));
    }

    @Test
    @DisplayName("6a. Manual-ID child без родителя — Исключение")
    void testManualIdChildWithoutParentThrows() throws Exception {
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject parent = new HashPolicyParentSingleObjectChildSingleObject();
        HashPolicyChildSingleObject child = new HashPolicyChildSingleObject();
        child.setId(42L);
        child.setParent(parent);
        storage.save(child);
        assertThrows(XdStorageRuntimeException.class, () -> storage.commitTransaction(tx));
    }

    @Test
    @DisplayName("6b. Parent с AutoSave + Auto-ID child — Успешно")
    void testAutoSaveParentWithAutoIdChildSuccess() throws Exception {
        tx = storage.beginTransaction();
        HashPolicyParentSingleObjectChildSingleObject parent = new HashPolicyParentSingleObjectChildSingleObject();
        HashPolicyChildSingleObject child = new HashPolicyChildSingleObject();
        child.setParent(parent);
        parent.addChild(child);
        storage.save(parent);  // cascade saves child with auto-generated ID
        assertDoesNotThrow(() -> storage.commitTransaction(tx));
        assertNotNull(parent.getId());
        assertNotNull(child.getId());
    }
}
