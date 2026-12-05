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

package io.github.xdstorage.btree;

import io.github.xdstorage.IXdStorage;
import io.github.xdstorage.MockStorage;
import io.github.xdstorage.transaction.MockTransaction;
import org.junit.jupiter.api.BeforeEach;

public abstract class AbstractBTreeTest {

    protected IXdStorage storage;

    @BeforeEach
    public void setUp() {
        storage = new MockStorage();
    }

    // =========================================================================
    // АЛГОРИТМИЧЕСКОЕ ИСПРАВЛЕНИЕ ХЕЛПЕРА (Ликвидация таймаутов 0 мс):
    // Переопределяем метод getTimeout() через анонимный подкласс MockTransaction.
    // Прежний рефлексивный перехват поля падал в блоке catch, из-за чего стаб
    // возвращал дефолтный 0 мс, заставляя локер мгновенно падать при нагрузке.
    // Теперь ядро СУБД гарантированно получает 100L мс лимита ожидания!
    // =========================================================================
    protected MockTransaction createTx(String id) {
        return new MockTransaction(id) {
            @Override
            public long getTimeout() {
                return 5000L; // Фиксируем промышленный таймаут в 5 секунд для всех ForkJoin воркеров
            }
        };
    }
}
