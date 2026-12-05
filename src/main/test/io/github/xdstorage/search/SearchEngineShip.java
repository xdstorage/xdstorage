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

package io.github.xdstorage.search;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectIdIndexType;
import io.github.xdstorage.annotations.XdStorageObjectChildSearchIndex;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;
import io.github.xdstorage.index.XdStorageIndexType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Тестовая сущность поискового движка: корабль с дочерними объектами во ВСЕХ формах
 * контейнеров (одиночный объект, коллекция, массив, карта).
 * ВАЖНО (R-49): класс ОБЯЗАН быть верхнего уровня - рантайм-генератор оберток СУБД
 * пишет binary-name вложенного класса (Outer$Inner), который javac JDK 9+ в исходнике
 * именованного пакета не разрешает; генерация оберток для вложенных сущностей
 * деградирует в dummy, а чтение объектов падает.
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
@XdStorageObjectIdIndexType(indexType = XdStorageIndexType.BTree, t = 4)
@XdStorageObjectSearchIndex(indexName = "ship_idx", indexFieldNames = {"name", "tonnage"}, t = 8, childrenIndexes = {
        @XdStorageObjectChildSearchIndex(childFieldName = "captain", childClassIndexName = "crew_idx"),
        @XdStorageObjectChildSearchIndex(childFieldName = "crew", childClassIndexName = "crew_idx"),
        @XdStorageObjectChildSearchIndex(childFieldName = "passengers", childClassIndexName = "crew_idx"),
        @XdStorageObjectChildSearchIndex(childFieldName = "visitors", childClassIndexName = "crew_idx"),
})
public class SearchEngineShip {
    @XdStorageObjectId
    private Long id;
    private String name;
    private int tonnage;
    private SearchEngineCrewMember captain;
    private List<SearchEngineCrewMember> crew;
    private SearchEngineCrewMember[] passengers;
    private Map<String, SearchEngineCrewMember> visitors;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public int getTonnage() { return tonnage; }
    public void setTonnage(int tonnage) { this.tonnage = tonnage; }
    public SearchEngineCrewMember getCaptain() { return captain; }
    public void setCaptain(SearchEngineCrewMember captain) { this.captain = captain; }
    public List<SearchEngineCrewMember> getCrew() { return crew; }
    public void setCrew(List<SearchEngineCrewMember> crew) { this.crew = crew; }
    public SearchEngineCrewMember[] getPassengers() { return passengers; }
    public void setPassengers(SearchEngineCrewMember[] passengers) { this.passengers = passengers; }
    public Map<String, SearchEngineCrewMember> getVisitors() { return visitors; }
    public void setVisitors(Map<String, SearchEngineCrewMember> visitors) { this.visitors = visitors; }

    public void addCrewMember(SearchEngineCrewMember member) {
        if (crew == null) {
            crew = new ArrayList<>();
        }
        crew.add(member);
    }
}
