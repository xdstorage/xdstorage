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

package io.github.xdstorage.foreignkey;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.exceptions.XdStorageRuntimeException;
import io.github.xdstorage.utils.XdStorageClassMetadataRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Спецификация Foreign Key: Тестирование структурных групп")
public class StructuralGroupsForeignKeySpecificationTest extends AbstractForeignKeySpecificationTest {

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class ComplexParent {
        @XdStorageObjectId public Long id;
        @XdStorageAutoSave public GroupChild[] arrayChildren;
        @XdStorageAutoSave public Collection<GroupChild> collectionChildren;
        @XdStorageAutoSave public Map<String, GroupChild> mapChildren;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public GroupChild[] getArrayChildren() { return arrayChildren; }
        public void setArrayChildren(GroupChild[] a) { this.arrayChildren = a; }
        public Collection<GroupChild> getCollectionChildren() { return collectionChildren; }
        public void setCollectionChildren(Collection<GroupChild> c) { this.collectionChildren = c; }
        public Map<String, GroupChild> getMapChildren() { return mapChildren; }
        public void setMapChildren(Map<String, GroupChild> m) { this.mapChildren = m; }
    }

    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class GroupChild {
        @XdStorageObjectId public Long id;
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
    }

    private io.github.xdstorage.utils.XdStorageClassInfo parentMeta;
    private io.github.xdstorage.utils.XdStorageClassInfo childMeta;

    @BeforeEach
    void initMetadata() {
        parentMeta = XdStorageClassMetadataRegistry.getClassInfo(ComplexParent.class);
        childMeta = XdStorageClassMetadataRegistry.getClassInfo(GroupChild.class);
    }

    @Test
    @DisplayName("Группа 1: Родитель имеет Array дочерних объектов")
    void testArrayChildrenGroup() throws Exception {
        GroupChild c1 = new GroupChild(); c1.setId(101L);
        ComplexParent parent = new ComplexParent(); parent.setId(10L);
        parent.setArrayChildren(new GroupChild[]{c1});

        registry.getOutcomeRelations(parentMeta);
        registry.getIncomeRelations(childMeta);

        engine.process(parent, XdStorageForeignKeyObjectChangeType.INSERT, transaction);

        IXdStorageForeignKeyResource fkResource = resourcesManager.lockForeignKeyResource(parentMeta, childMeta,
                parentMeta.getFields().get("arrayChildren"), transaction);
        Collection<Object> links = fkResource.readByParentObjectId(10L, transaction);
        assertEquals(1, links.size());
        assertTrue(links.contains(101L));
    }

    @Test
    @DisplayName("Группа 2: Родитель имеет Collection дочерних объектов")
    void testCollectionChildrenGroup() throws Exception {
        GroupChild c1 = new GroupChild(); c1.setId(201L);
        ComplexParent parent = new ComplexParent(); parent.setId(20L);
        parent.setCollectionChildren(Collections.singletonList(c1));

        registry.getOutcomeRelations(parentMeta);
        registry.getIncomeRelations(childMeta);

        engine.process(parent, XdStorageForeignKeyObjectChangeType.INSERT, transaction);

        IXdStorageForeignKeyResource fkResource = resourcesManager.lockForeignKeyResource(parentMeta, childMeta,
                parentMeta.getFields().get("collectionChildren"), transaction);
        Collection<Object> links = fkResource.readByParentObjectId(20L, transaction);
        assertEquals(1, links.size());
        assertTrue(links.contains(201L));
    }

    @Test
    @DisplayName("Группа 3: Родитель имеет Map дочерних объектов (Каскад по Values)")
    void testMapChildrenValuesGroup() throws Exception {
        GroupChild c1 = new GroupChild(); c1.setId(301L);
        ComplexParent parent = new ComplexParent(); parent.setId(30L);

        Map<String, GroupChild> map = new HashMap<>();
        map.put("ignored_key_string", c1); // Ключи игнорируются каскадом СУБД, проверяются только Values
        parent.setMapChildren(map);

        registry.getOutcomeRelations(parentMeta);
        registry.getIncomeRelations(childMeta);

        engine.process(parent, XdStorageForeignKeyObjectChangeType.INSERT, transaction);

        IXdStorageForeignKeyResource fkResource = resourcesManager.lockForeignKeyResource(parentMeta, childMeta,
                parentMeta.getFields().get("mapChildren"), transaction);
        Collection<Object> links = fkResource.readByParentObjectId(30L, transaction);
        assertEquals(1, links.size());
        assertTrue(links.contains(301L));
    }

    @Test
    @DisplayName("Инвариант Групп: Удаление родителя при наличии хотя бы одного живого ребенка в коллекции — Отказ")
    void testDeleteParentWithActiveCollectionChildrenThrows() throws Exception {
        ComplexParent parent = new ComplexParent(); parent.setId(55L);

        registry.getOutcomeRelations(parentMeta);
        registry.getIncomeRelations(childMeta);

        IXdStorageForeignKeyResource fkResource = resourcesManager.lockForeignKeyResource(parentMeta, childMeta,
                parentMeta.getFields().get("collectionChildren"), transaction);
        // Эмулируем наличие связи в базе данных СУБД. Ребенок должен быть ЖИВ (записан в
        // хранилище) — фантомная пара (torn-fill остаток) по текущему канону растворяется,
        // а не ветоируется.
        GroupChild liveChild = new GroupChild(); liveChild.setId(999L);
        seedEntity(999L, liveChild);
        fkResource.insert(55L, 999L, transaction);

        // Согласно ТЗ: удаление родителя при живом ребенке — вето на фазе 1
        // (armed waiter не разрешается: ребенок жив, ссылка остается).
        engine.process(parent, XdStorageForeignKeyObjectChangeType.DELETE, transaction);

        assertThrows(XdStorageRuntimeException.class,
                () -> fkResource.performFirstPhaseCommit(transaction, null),
                "Фаза 1 обязана ветоировать удаление родителя при живом ребенке");
    }
}
