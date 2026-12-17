/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.xdstorage.reliability.entities;

import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.annotations.XdStorageParentObject;
import io.github.xdstorage.XdStoragePolicy;

/** 51-READCOMMIT fixture: the kid (the parent backlink). Top-level = the
 *  wrapper-generator contract. */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class RcKid {

    @XdStorageObjectId
    private String id;

    @XdStorageParentObject
    private RcFam parent;

    private String name;

    public RcKid() {
    }

    public RcKid(final String id, final String name) {
        this.id = id;
        this.name = name;
    }

    public String getId() { return id; }
    public void setId(final String id) { this.id = id; }
    public RcFam getParent() { return parent; }
    public void setParent(final RcFam parent) { this.parent = parent; }
    public String getName() { return name; }
    public void setName(final String name) { this.name = name; }
}
