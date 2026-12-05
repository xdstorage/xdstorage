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

package io.github.xdstorage.entities;

import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;

@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class XdUniverse {

    @XdStorageObjectId
    private String id;

    private Collection<XdGalaxy> galaxies;

    public String getId() {
        return id;
    }

    public void setId(final String id) {
        this.id = id;
    }

    public Collection<XdGalaxy> getGalaxies() {
        return galaxies != null ? galaxies : Collections.emptyList();
    }

    public void setGalaxies(Collection<XdGalaxy> galaxies) {
        this.galaxies = galaxies;
    }

    public void addGalaxy(XdGalaxy galaxy) {
        if (galaxies == null) {
            galaxies = new ArrayList<>();
        }
        galaxies.add(galaxy);
    }

    public XdGalaxy getGalaxy(final int index) {
        final Iterator<XdGalaxy> it = galaxies.iterator();
        for (int i = 0; it.hasNext(); ++i) {
            final XdGalaxy gal = it.next();
            if (i == index)
                return gal;
        }
        return null;
    }

    public XdGalaxy removeGalaxy(int index) {
        final Iterator<XdGalaxy> it = galaxies.iterator();
        for (int i = 0; it.hasNext(); ++i) {
            final XdGalaxy gal = it.next();
            if (i == index) {
                it.remove();
                return gal;
            }
        }
        return null;
    }

    @Override
    public String toString() {
        final StringBuilder sb = new StringBuilder("XdUniverse { \r\n");
        sb.append(" idgeneration: ").append(id).append("\r\n");

        if(galaxies != null)
            for (final XdGalaxy galaxy : galaxies) {
                sb.append(", ").append(galaxy.toString()).append("\r\n");
            }
        sb.append(" }");
        return sb.toString();
    }
}
