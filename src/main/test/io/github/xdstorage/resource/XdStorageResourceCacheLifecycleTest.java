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

import io.github.xdstorage.exceptions.XdStorageRuntimeException;
import io.github.xdstorage.transaction.XdStorageTransaction;
import io.github.xdstorage.transaction.XdStorageTransactionResourceChanges;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@DisplayName("Unit-Группа 4: Транзакционный жизненный цикл и Двухфазный коммит (2PC)")
public class XdStorageResourceCacheLifecycleTest extends AbstractXdStorageResourceCacheTest {

    private XdStorageTransaction tx;
    private XdStorageTransactionResourceChanges collector;

    @BeforeEach
    public void initTxContext() throws Exception {
        tx = createTx("TX-ACID", 1000L);
        collector = new XdStorageTransactionResourceChanges(mock(io.github.xdstorage.resource.XdStorageResource.class));
        resourceCache.fillCache(Collections.singletonList(new TestEntity(777L, "Base")));

        TestEntity node = new TestEntity(777L, "Mutated");
        resourceCache.update(node, tx);
    }

    @Test
    @DisplayName("Прямой commit() без прохождения фаз подготовки 2PC обязан падать с исключением")
    public void testCommit_Without2PhasePreparation_ShouldThrowException() {
        assertThrows(XdStorageRuntimeException.class, () -> resourceCache.commit(tx),
                "Инвариант двухфазной фиксации пробит! Кэш позволил сделать commit() без prepare/perform!");
    }

    @Test
    @DisplayName("Каноническая цепочка 2PC (prepare -> perform -> commit) должна успешно фиксировать изменения")
    public void testCommit_Full2PCSymmetricSuccess() throws Exception {
        resourceCache.prepareCommit(tx, collector);
        resourceCache.performCommit(tx, collector);

        assertDoesNotThrow(() -> resourceCache.commit(tx));

        XdStorageTransaction freshReaderTx = createTx("TX-READER", 2000L);
        TestEntity committedNode = (TestEntity) resourceCache.read(777L, freshReaderTx);
        assertEquals("Mutated", committedNode.getValue());
    }

    @Test
    @DisplayName("rollback() должен полностью аннулировать транзитные изменения сессии")
    public void testRollback_ShouldRevertChanges() throws Exception {
        resourceCache.rollback(tx);

        XdStorageTransaction freshReaderTx = createTx("TX-READER", 2000L);
        TestEntity revertedNode = (TestEntity) resourceCache.read(777L, freshReaderTx);
        assertEquals("Base", revertedNode.getValue());
    }

    @Test
    @DisplayName("clear() должен бесшовно вырезать транзакционные контексты из оперативной памяти")
    public void testClear_ShouldPurgeTransactionContextMaps() throws Exception {
        assertTrue(resourceCache.hasChanges(tx));

        resourceCache.clear(tx);

        assertFalse(resourceCache.hasChanges(tx));
    }
}
