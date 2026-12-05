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

package io.github.xdstorage.properties;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** PROPTEST Этап 2: the container-jungle entity (the embedded default policy). */
public class PropJungle {
    private List<List<String>> deepList = new ArrayList<>();
    private Map<String, List<Long>> listMap = new HashMap<>();
    private List<Map<String, String>> mapList = new ArrayList<>();
    private String[] stringArray = new String[0];
    private Long[] longArray = new Long[0];
    private int[] intArray = new int[0];

    public List<List<String>> getDeepList() {
        return deepList;
    }

    public void setDeepList(final List<List<String>> deepList) {
        this.deepList = deepList;
    }

    public Map<String, List<Long>> getListMap() {
        return listMap;
    }

    public void setListMap(final Map<String, List<Long>> listMap) {
        this.listMap = listMap;
    }

    public List<Map<String, String>> getMapList() {
        return mapList;
    }

    public void setMapList(final List<Map<String, String>> mapList) {
        this.mapList = mapList;
    }

    public String[] getStringArray() {
        return stringArray;
    }

    public void setStringArray(final String[] stringArray) {
        this.stringArray = stringArray;
    }

    public Long[] getLongArray() {
        return longArray;
    }

    public void setLongArray(final Long[] longArray) {
        this.longArray = longArray;
    }

    public int[] getIntArray() {
        return intArray;
    }

    public void setIntArray(final int[] intArray) {
        this.intArray = intArray;
    }
}
