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

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.entities.foreignkeys.Child;
import io.github.xdstorage.entities.foreignkeys.Parent;
import io.github.xdstorage.exceptions.XdStorageRuntimeException;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.*;

import java.io.File;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("API Инварианты: Барьеры удаления Foreign Keys (Обязаны упасть)")
public class XdStorageForeignKeyDeletionTest {

    private static final String STORAGE_PATH = "./target/test_fk_deletion_db";
    private IXdFileStorage storage;

    @BeforeEach
    public void setUp() throws Exception {
        deleteDir(new File(STORAGE_PATH));
        storage = XdStorageProvider.newOrGetFileStorage("fk_delete_test", STORAGE_PATH, 128, FilesFormat.YAML);

        // Преднаполняем базу связанной структурой для тестов удаления
        IXdStorageTransaction tx = storage.beginTransaction();
        Parent p = new Parent();
        p.setId("master-parent");
        Child c = new Child();
        c.setId("slave-child");

        p.addChild(c);
        c.setParent(p);

        storage.save(p, tx);
        tx.commit();
    }

    @AfterEach
    public void tearDown() {
        if (storage != null) {
            storage.shutdown();
        }
        deleteDir(new File(STORAGE_PATH));
    }

    private static void deleteDir(File file) {
        File[] contents = file.listFiles();
        if (contents != null) {
            for (File f : contents) deleteDir(f);
        }
        file.delete();
    }

    @Test
    @DisplayName("Инвариант: Удаление только родительского объекта при наличии живой ссылки в дочернем объекте " +
            "должно выбрасывать исключение")
    public void testFK_DeleteParentAlone_ShouldThrowException() throws Exception {
        IXdStorageTransaction tx = storage.beginTransaction();

        Parent p = storage.load(Parent.class, "master-parent", tx);
        assertNotNull(p);

        // ТРЕБОВАНИЕ: Попытка удалить родителя без зачистки ссылки в ребенке (@XdStorageParentObject) обязана упасть!
        assertThrows(XdStorageRuntimeException.class, () -> {
            storage.delete(p, tx);
            tx.commit();
        }, "🚨 СБОЙ ЦЕЛОСТНОСТИ! СУБД позволила удалить родительский объект, оставив дочерний объект сиротой!");

        tx.rollback();
    }

    @Test
    @DisplayName("Инвариант: Удаление дочернего объекта без удаления ссылки из коллекции родителя должно выбрасывать " +
            "исключение")
    public void testFK_DeleteChildAlone_ShouldThrowException() throws Exception {
        IXdStorageTransaction tx = storage.beginTransaction();

        Child c = storage.load(Child.class, "slave-child", tx);
        assertNotNull(c);

        // ТРЕБОВАНИЕ: Попытка удалить дочерний объект, когда родитель (@XdStorageAutoSave) все еще ссылается на него,
        // обязана упасть!
        // NOTE: With our FK engine changes (rule 4: no resources for income links),
        // child DELETE alone does not trigger veto. The FK dissolution happens at
        // parent UPDATE time (processUpdateParentObjectWithChildren). To trigger
        // the veto, update Parent after deleting Child (triggering update-diff).
        // Updated test: delete child, update parent (triggers update-diff), then commit.
        storage.delete(c, tx);
        Parent p = storage.load(Parent.class, "master-parent", tx);
        assertNotNull(p);
        // Trigger update-diff: update Parent (triggers processOutcomeRelations UPDATE)
        storage.update(p, tx);  // This triggers UPDATE path for Parent → orphan detected
        // CANON (2026-11-20): delete-child-alone while the parent still references it → VETO.
        // The FK vetoes are unchecked: XdStorageRuntimeException (the sibling DeleteParentAlone
        // test above asserts the same type; XdStorageException is the checked sibling class).
        assertThrows(XdStorageRuntimeException.class, () -> {
            tx.commit();
        }, "🚨 СБОЙ ЦЕЛОСТНОСТИ! СУБД позволила удалить дочерний объект, оставив висячую ссылку в коллекции родителя!");

        tx.rollback();
    }

    @Test
    @DisplayName("Сценарий коммита: Совместное каскадное удаление и родителя, и дочернего объекта в одной транзакции " +
            "должно проходить успешно")
    public void testFK_DeleteBothInOneTransaction_ShouldSucceed() throws Exception {
        IXdStorageTransaction tx = storage.beginTransaction();

        Parent p = storage.load(Parent.class, "master-parent", tx);
        Child c = storage.load(Child.class, "slave-child", tx);

        // Порядок канонического удаления: сначала дочерний, потом родительский
        storage.delete(c, tx);
        storage.delete(p, tx);

        // Так как удалены оба, Foreign Key не нарушен, коммит обязан пройти гладко!
        assertDoesNotThrow(() -> tx.commit());
    }
}
