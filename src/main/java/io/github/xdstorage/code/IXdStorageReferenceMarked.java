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

package io.github.xdstorage.code;

/**
 * R-53: маркер парсерных стабов инфраструктурных объектов СУБД (узлы B+Дерева).
 *
 * {@link io.github.xdstorage.serialization.yaml.XdStorageYamlBlockObjectsReader#readReference}
 * материализует ссылку как {@code newInstance()} с заполненным только идентификатором.
 * Для доменных сущностей стабы опознаются через {@link IXdStorageSimpleWrapper}, но
 * инфраструктурные классы обертками не являются — без этого маркера
 * {@code XdStorageObjectUtils.isReference} возвращал false для парсерного стаба,
 * R-38 догрузка не срабатывала, и после переоткрытия базы все спуски по B+Дереву
 * шли по пустому узлу (P0: PERFORMANCE-RECOMMENDATIONS.md §6).
 *
 * Контракт: реальный (материализованный/созданный в памяти) инстанс возвращает false,
 * парсерный стаб — true. Флаг персистится вместе с объектом: на диске у живой ноды
 * он восстановится как false, у стаба (newInstance до парсинга полей) — true по умолчанию.
 */
public interface IXdStorageReferenceMarked {

    /**
     * Whether this instance is a parser stub — a reference materialized as an id-only
     * placeholder that has not been loaded from disk yet.
     *
     * @return {@code true} for a parser stub, {@code false} for a real (materialized
     *         or in-memory created) instance
     */
    boolean isReference();
}
