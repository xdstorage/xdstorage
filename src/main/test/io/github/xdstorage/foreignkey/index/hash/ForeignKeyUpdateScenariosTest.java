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

package io.github.xdstorage.foreignkey.index.hash;

import io.github.xdstorage.entities.foreignkeys.index.hash.HashIndexChildAutoId;
import io.github.xdstorage.entities.foreignkeys.index.hash.HashIndexParentAutoId;
import io.github.xdstorage.exceptions.XdStorageRuntimeException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Вторичные ключи: Сценарии обновления")
public class ForeignKeyUpdateScenariosTest extends AbstractForeignKeyBaseSpecificationTest {

    private Long parentId;
    private final List<Long> childrenIds = new ArrayList<>();

    @BeforeEach
    void prepareBaselineData() throws Exception {
        tx = storage.beginTransaction();
        HashIndexParentAutoId parent = new HashIndexParentAutoId();
        HashIndexChildAutoId child1 = new HashIndexChildAutoId(); child1.setParent(parent); parent.addChild(child1);
        HashIndexChildAutoId child2 = new HashIndexChildAutoId(); child2.setParent(parent); parent.addChild(child2);

        storage.save(parent);
        storage.commitTransaction(tx);

        parentId = parent.getId();
        childrenIds.add(child1.getId());
        childrenIds.add(child2.getId());
    }

    @Test
    @DisplayName("1. Удаление ребенка из коллекции родителя и обновление только родителя -> Успешный commit (Правило " +
            "4: удаление из коллекции ≠ удаление объекта)")
    void testUpdateOnlyParentAfterRemovingChildSuccess() throws Exception {
        tx = storage.beginTransaction();
        HashIndexParentAutoId parent = storage.load(HashIndexParentAutoId.class, parentId);

        // Находим и удаляем первого ребенка локально из коллекции
        HashIndexChildAutoId targetChild = parent.getChildren().iterator().next();
        parent.getChildren().remove(targetChild);

        storage.update(parent);

        assertDoesNotThrow(() -> storage.commitTransaction(tx));
    }

    @Test
    @DisplayName("2. Удаление ребенка из коллекции родителя и удаление только ребенка (без апдейта родителя) -> " +
            "Ошибка на commit")
    void testDeleteOnlyChildWithoutUpdatingParentThrows() throws Exception {
        tx = storage.beginTransaction();
        HashIndexParentAutoId parent = storage.load(HashIndexParentAutoId.class, parentId);
        HashIndexChildAutoId targetChild = parent.getChildren().iterator().next();

        storage.delete(targetChild); // Родительский узел не обновлен, ссылка в индексе зависла

        assertThrows(XdStorageRuntimeException.class, () -> storage.commitTransaction(tx));
    }

    @Test
    @DisplayName("3. Удаление ребенка из коллекции родителя, обновление родителя и удаление ребенка -> Успешный commit")
    void testUpdateParentAndDeleteChildSuccess() throws Exception {
        tx = storage.beginTransaction();
        HashIndexParentAutoId parent = storage.load(HashIndexParentAutoId.class, parentId);

        HashIndexChildAutoId targetChild = null;
        for (HashIndexChildAutoId c : parent.getChildren()) {
            if (c.getId().equals(childrenIds.get(0))) { targetChild = c; break; }
        }

        parent.getChildren().remove(targetChild);

        storage.update(parent);
        storage.delete(targetChild);

        assertDoesNotThrow(() -> storage.commitTransaction(tx));
    }

    @Test
    @DisplayName("4. Удаление всех детей из коллекции родителя и обновление только родителя -> Успешный commit " +
            "(Правило 4: удаление из коллекции ≠ удаление объекта)")
    void testUpdateOnlyParentAfterRemovingAllChildrenSuccess() throws Exception {
        tx = storage.beginTransaction();
        HashIndexParentAutoId parent = storage.load(HashIndexParentAutoId.class, parentId);

        parent.getChildren().clear();
        storage.update(parent);

        assertDoesNotThrow(() -> storage.commitTransaction(tx));
    }

    @Test
    @DisplayName("5. Удаление всех детей из коллекции родителя, обновление родителя и удаление всех детей -> " +
            "Успешный commit")
    void testUpdateParentAndDeleteAllChildrenSuccess() throws Exception {
        tx = storage.beginTransaction();
        HashIndexParentAutoId parent = storage.load(HashIndexParentAutoId.class, parentId);

        List<HashIndexChildAutoId> toDelete = new ArrayList<>(parent.getChildren());
        parent.getChildren().clear();

        storage.update(parent);
        for (HashIndexChildAutoId child : toDelete) {
            storage.delete(child);
        }

        assertDoesNotThrow(() -> storage.commitTransaction(tx));
    }

    @Test
    @DisplayName("6. Удаление ребенка из коллекции родителя, обновление родителя и удаление другого ребенка (ссылка " +
            "в родителе жива) -> ВЕТО: висячая ссылка")
    void testUpdateParentAndDeleteAnotherChildWithLiveReferenceThrows() throws Exception {
        tx = storage.beginTransaction();
        HashIndexParentAutoId parent = storage.load(HashIndexParentAutoId.class, parentId);

        HashIndexChildAutoId targetChild = null;
        HashIndexChildAutoId deleteChild = null;
        for (HashIndexChildAutoId c : parent.getChildren()) {
            if (c.getId().equals(childrenIds.get(0))) { targetChild = c; }
            else { deleteChild = c; }
        }

        parent.getChildren().remove(targetChild);

        storage.update(parent);
        storage.delete(deleteChild);

        // CANON (архитектор, 2026-11-20): на коммите сохранённая коллекция родителя всё ещё
        // ссылается на удалённый deleteChild — висячая ссылка = вето. То же конечное состояние,
        // что в DeleteScenarios.testDeleteOnlyOneChildThrows → тот же вердикт. Rule 4
        // («удаление из коллекции ≠ удаление объекта») остаётся доказан тестом 4:
        // targetChild удалён из коллекции, но НЕ удалён как объект — и вето здесь не о нём.
        assertThrows(XdStorageRuntimeException.class, () -> storage.commitTransaction(tx));
    }
}
