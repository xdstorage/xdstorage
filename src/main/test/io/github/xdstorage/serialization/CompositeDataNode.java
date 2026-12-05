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

package io.github.xdstorage.serialization;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;


// Детерминированный составной POJO-объект для проверки маршалинга полей СУБД
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class CompositeDataNode {
    // Ядро СУБД ищет аннотацию идентификатора или поле id/idgeneration для рефлексии
    @XdStorageObjectId
    private Long idgeneration;
    private String nodeName;
    private int version;
    private double threshold;
    private boolean isActive;

    // Пустой конструктор обязателен для рефлексивной десериализации (newInstance)
    public CompositeDataNode() {
    }

    public CompositeDataNode(Long idgeneration, String nodeName, int version, double threshold, boolean isActive) {
        this.idgeneration = idgeneration;
        this.nodeName = nodeName;
        this.version = version;
        this.threshold = threshold;
        this.isActive = isActive;
    }

    public Long getIdgeneration() {
        return idgeneration;
    }

    public String getNodeName() {
        return nodeName;
    }

    public int getVersion() {
        return version;
    }

    public double getThreshold() {
        return threshold;
    }

    public boolean getIsActive() {
        return isActive;
    }

    public void setIdgeneration(Long idgeneration) {
        this.idgeneration = idgeneration;
    }

    public void setNodeName(String nodeName) {
        this.nodeName = nodeName;
    }

    public void setVersion(int version) {
        this.version = version;
    }

    public void setThreshold(double threshold) {
        this.threshold = threshold;
    }

    public void setIsActive(boolean active) {
        isActive = active;
    }
}
