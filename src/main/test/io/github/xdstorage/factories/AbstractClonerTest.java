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

package io.github.xdstorage.factories;

import io.github.xdstorage.IXdStorage;
import io.github.xdstorage.transaction.XdStorageTransaction;
import org.junit.jupiter.api.BeforeEach;


import static org.mockito.Mockito.*;

public abstract class AbstractClonerTest {

    protected IXdStorageReferenceProvider mockProvider;
    protected IXdStorage mockStorage;
    protected XdStorageTransaction mockTx;
    protected XdStorageSmartCloner smartCloner;

    @BeforeEach
    public void setUp() {
        mockProvider = mock(IXdStorageReferenceProvider.class);
        mockStorage = mock(IXdStorage.class);
        mockTx = mock(XdStorageTransaction.class);

        when(mockTx.getTransactionId()).thenReturn("tx-cloner-test-123");
        when(mockTx.getTimeout()).thenReturn(100L);

        smartCloner = new XdStorageSmartCloner(mockProvider);
    }

    // Хелперы для сборки циклических POJO сущностей
    public static class CyclicParent {
        private Long id;
        private CyclicChild child;
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public CyclicChild getChild() { return child; }
        public void setChild(CyclicChild child) { this.child = child; }
    }

    public static class CyclicChild {
        private Long id;
        private CyclicParent parent;
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public CyclicParent getParent() { return parent; }
        public void setParent(CyclicParent parent) { this.parent = parent; }
    }
}
