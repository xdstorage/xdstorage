/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.xdstorage.reliability.entities;

import io.github.xdstorage.annotations.XdStorageAutoSave;
import io.github.xdstorage.annotations.XdStorageLoadByGetMethod;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.XdStoragePolicy;

import java.util.ArrayList;
import java.util.List;

/** 51-READCOMMIT fixture: the parent with the LAZY AutoSave kids. Top-level =
 *  the wrapper-generator contract (the nested generics break the generated
 *  source — the live-run finding). */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
public class RcFam {

    @XdStorageObjectId
    private String id;

    @XdStorageAutoSave
    @XdStorageLoadByGetMethod
    private List<RcKid> kids = new ArrayList<>();

    public RcFam() {
    }

    public RcFam(final String id) {
        this.id = id;
    }

    public String getId() { return id; }
    public void setId(final String id) { this.id = id; }
    public List<RcKid> getKids() { return kids; }
    public void setKids(final List<RcKid> kids) { this.kids = kids; }
}
