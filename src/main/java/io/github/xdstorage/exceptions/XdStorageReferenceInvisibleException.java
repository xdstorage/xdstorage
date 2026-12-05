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
 * R-58: ссылка невидима В СНАПШОТЕ читателя (запись существует, но закоммичена
 * после начала транзакции читателя / откатена). Это НЕ повреждение данных — это
 * штатный ответ MVCC: «в вашей версии графа этого элемента нет». Гидрация
 * ленивых коллекций сгенерированных врапперов пропускает такие элементы
 * (элемент просто не входит в видимую версию графа), в отличие от
 * {@link XdStorageException}, которая означает реальную висячую ссылку.
 */
public class XdStorageReferenceInvisibleException extends XdStorageException {

    /** Creates the exception with a message.
     *
     * @param message the detail message
     */
    public XdStorageReferenceInvisibleException(final String message) {
        super(message);
    }

    /** Creates the exception with a message and a cause.
     *
     * @param message the detail message
     * @param cause   the underlying cause
     */
    public XdStorageReferenceInvisibleException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
