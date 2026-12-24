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

package io.github.xdstorage.exceptions;

/**
 * F1/F4 (docs/tasks/2.4.0/01, 02): ГРОМКИЙ ОТКАЗ снимка — версия записи, которую
 * SNAPSHOT-читатель должен видеть по своему snapshotSerial, ВЫЧИЩЕНА из памяти, и
 * отдать «какую-то» версию значило бы показать состояние, которого никогда не было.
 * Контракт (утверждён владельцем 2026-12-23, «полка активных» + документированная
 * граница): перечитай в свежей транзакции — отказ повторяемый, как конфликт
 * first-committer-wins; данные не теряются и не смешиваются. Runtime (как и конфликт),
 * чтобы клиентские ретраи ловили его тем же catch-ем. Класс ждёт имплементацию
 * (задачи 2.4.0/01+02); контральный пин = XdStorageSnapshotContractPinTest.
 */
public class XdStorageStaleSnapshotException extends XdStorageRuntimeException {

    /** Builds the stale-snapshot refusal with the message.
     *
     * @param message the record identity and the reader's serial
     */
    public XdStorageStaleSnapshotException(final String message) {
        super(message);
    }

    /** Builds the stale-snapshot refusal with the cause.
     *
     * @param message the record identity and the reader's serial
     * @param cause   the underlying reload/recovery failure
     */
    public XdStorageStaleSnapshotException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
