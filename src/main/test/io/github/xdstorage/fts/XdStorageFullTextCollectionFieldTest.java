/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.xdstorage.fts;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStoragePolicy;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.annotations.XdStorageFullTextSearchField;
import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 47 FTS: the collection fields pack — the maintainer's spec «строка или
 * коллекция строк»: the List/Set of Strings index per-element (the tags field
 * = the prime case). The registry flag + the manager's per-element analysis.
 */
@DisplayName("47 FTS: коллекции строк в индексе")
public class XdStorageFullTextCollectionFieldTest {

    @TempDir
    Path temp;

    private IXdFileStorage storage() {
        return XdStorageProvider.newOrGetFileStorage("fts-coll-" + System.nanoTime(),
                temp.resolve("db").toString(), XdStorageConfig.builder().build());
    }

    private Collection<String> hitIds(final Collection<XdStorageStringTermsHit> hits) {
        return hits.stream().map(h -> String.valueOf(h.getObjectId())).sorted().collect(Collectors.toList());
    }

    @Test
    @DisplayName("List<String> тег: каждый элемент индексируется")
    public void listElementsFindable() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final TaggedNote note = new TaggedNote("note-1", "тело заметки",
                    Arrays.asList("journal", "recovery"));
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(note);
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(Arrays.asList("note-1"),
                    hitIds(storage.find(TaggedNote.class, null, "journal", 50, readTx)));
            assertEquals(Arrays.asList("note-1"),
                    hitIds(storage.find(TaggedNote.class, null, "recovery", 50, readTx)));
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("строковое поле и коллекция работают вместе на одной сущности")
    public void stringAndCollectionTogether() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new TaggedNote("note-1", "восстановление после сбоя",
                    Arrays.asList("journal")));
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(Arrays.asList("note-1"),
                    hitIds(storage.find(TaggedNote.class, null, "восстановление", 50, readTx)),
                    "the plain String field indexed beside the collection");
            assertEquals(Arrays.asList("note-1"),
                    hitIds(storage.find(TaggedNote.class, null, "journal", 50, readTx)),
                    "the collection element indexed beside the String");
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("Set<String> тоже индексируется")
    public void setFieldIndexed() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final Set<String> tags = new LinkedHashSet<>();
            tags.add("checkpoint");
            final SetNote note = new SetNote("note-1", tags);
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(note);
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(Arrays.asList("note-1"),
                    hitIds(storage.find(SetNote.class, null, "checkpoint", 50, readTx)));
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("чужие элементы не дают фантомов")
    public void noPhantomsFromOtherNotes() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new TaggedNote("note-1", "первый", Arrays.asList("journal")));
            storage.save(new TaggedNote("note-2", "второй", Arrays.asList("unrelated")));
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(Arrays.asList("note-1"),
                    hitIds(storage.find(TaggedNote.class, null, "journal", 50, readTx)));
            assertEquals(0, storage.find(TaggedNote.class, null, "unrelated2", 50, readTx).size());
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("null-элементы коллекции пропускаются без падения")
    public void nullElementsSkipped() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final java.util.ArrayList<String> tags = new java.util.ArrayList<>();
            tags.add(null);
            tags.add("journal");
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new TaggedNote("note-1", "тело", tags));
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(Arrays.asList("note-1"),
                    hitIds(storage.find(TaggedNote.class, null, "journal", 50, readTx)));
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("пустая коллекция: save работает, поиск пуст")
    public void emptyCollectionFine() throws Exception {
        final IXdFileStorage storage = storage();
        try {
            final IXdStorageTransaction tx = storage.beginTransaction();
            storage.save(new TaggedNote("note-1", "тело", Arrays.asList()));
            storage.commitTransaction(tx);

            final IXdStorageTransaction readTx = storage.beginTransaction();
            assertEquals(0, storage.find(TaggedNote.class, null, "journal", 50, readTx).size());
            storage.rollbackTransaction(readTx);
        } finally {
            storage.shutdown();
        }
    }

    /** The mixed fixture: the plain String FTS field + the String collection. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class TaggedNote {
        @XdStorageObjectId
        private String id;
        @XdStorageFullTextSearchField
        private String text;
        @XdStorageFullTextSearchField
        private List<String> tags;

        public TaggedNote() {
        }

        public TaggedNote(final String id, final String text, final List<String> tags) {
            this.id = id;
            this.text = text;
            this.tags = tags;
        }

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public String getText() { return text; }
        public void setText(final String text) { this.text = text; }
        public List<String> getTags() { return tags; }
        public void setTags(final List<String> tags) { this.tags = tags; }
    }

    /** The Set-of-Strings fixture. */
    @XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsSingleObject)
    public static class SetNote {
        @XdStorageObjectId
        private String id;
        @XdStorageFullTextSearchField
        private Set<String> tags;

        public SetNote() {
        }

        public SetNote(final String id, final Set<String> tags) {
            this.id = id;
            this.tags = tags;
        }

        public String getId() { return id; }
        public void setId(final String id) { this.id = id; }
        public Set<String> getTags() { return tags; }
        public void setTags(final Set<String> tags) { this.tags = tags; }
    }
}
