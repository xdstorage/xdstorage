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

import io.github.xdstorage.IXdStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.BeforeEach;

import static org.mockito.Mockito.*;

public abstract class AbstractUtilsTest {

    protected IXdStorage mockStorage;
    protected IXdStorageTransaction mockTx;

    @BeforeEach
    public void baseSetUp() {
        mockStorage = mock(IXdStorage.class);
        mockTx = mock(IXdStorageTransaction.class);
        when(mockTx.getTransactionId()).thenReturn("tx-test-utils-id");
        when(mockTx.getTimeout()).thenReturn(100L);
    }

    // Тестовые JavaBeans сущности для рефлексивной проверки
    public static class SampleEntity {
        private Long id;
        private String value;
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getValue() { return value; }
        public void setValue(String value) { this.value = value; }
    }

    public static class CyclicParentEntity {
        private Long id;
        private CyclicChildEntity child;
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public CyclicChildEntity getChild() { return child; }
        public void setChild(CyclicChildEntity child) { this.child = child; }
    }

    public static class CyclicChildEntity {
        private Long id;
        private CyclicParentEntity parent;
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public CyclicParentEntity getParent() { return parent; }
        public void setParent(CyclicParentEntity parent) { this.parent = parent; }
    }
}
