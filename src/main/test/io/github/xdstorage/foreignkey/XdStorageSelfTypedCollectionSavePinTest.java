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

package io.github.xdstorage.foreignkey;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.exceptions.XdStorageRuntimeException;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tbfixtures.TbNestedNode;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AGELIFE-57 FINDING #3 (docs/tasks/2.2.0/57): THE SELF-TYPED COLLECTION pins. An
 * entity whose {@code @XdStorageAutoSave} collection carries its OWN type used to fail
 * the save LOUDLY — and the filed «the on-demand wrapper generation is broken» story
 * was the VICTIM, not the cause. The real root: the FK engine's parent-reference
 * lookup matched ANY field whose info's {@code valueClass} equals the parent class —
 * for a container that is the ELEMENT type — and fed the COLLECTION down the
 * parent-reference path: the id-field read answered «object is not an instance of
 * declaring class», and on the null-parent-id branch the raw ArrayList went into the
 * observable-wrapper generation (the uncompilable generic {@code E} source, the
 * compile-diagnostics exception).
 *
 * <p>Red-before proven 2026-12-04 twice: the original probe (the save of the self-typed
 * graph died in {@code XdStorageForeignKeyEngine.processIncomeRelations}) AND the
 * committed pins themselves run RED on the surgically reverted tree (the FK engine + the
 * observer service at the pre-fix state): the save throws the uncompilable
 * ArrayList-wrapper exception, the container pin fails on the message contract. THE FIX:
 * the parent reference filters skip the container shapes (a parent reference = a DIRECT
 * object reference); the observable-wrapper entry refuses the container input loudly
 * (the defense in depth).</p>
 */
@DisplayName("AGELIFE-57/3: self-типизированная AutoSave-коллекция пишется и читается строго")
public class XdStorageSelfTypedCollectionSavePinTest {

    @TempDir
    Path folder;

    @Test
    @DisplayName("self-typed граф пишется, переоткрытие читает детей (the fix)")
    public void selfTypedAutoSaveGraph_SavesAndServes_Strict() throws Exception {
        final Path db = folder.resolve("self");
        IXdFileStorage storage = XdStorageProvider.newOrGetFileStorage("st-w-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final TbNestedNode root = new TbNestedNode();
            root.setId("sn-1");
            final TbNestedNode a = new TbNestedNode();
            a.setId("sn-1-a");
            final TbNestedNode b = new TbNestedNode();
            b.setId("sn-1-b");
            root.addChild(a);
            root.addChild(b);
            storage.save(root, tx);
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
        // the strict reopen: the whole self-typed graph serves
        storage = XdStorageProvider.newOrGetFileStorage("st-r-" + System.nanoTime(),
                db.toString(), 128, FilesFormat.YAML);
        try {
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final TbNestedNode loaded = (TbNestedNode) storage.load(TbNestedNode.class, "sn-1", tx);
            assertNotNull(loaded, "the self-typed root loads");
            assertEquals(2, loaded.getChildren().size(), "the children serve after the reopen");
            storage.commitTransaction(tx);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("контейнер в observable-обёртке = громкий отказ с именем класса (глубинная защита)")
    public void containerIntoObservableWrapper_TheLoudNamedRefusal() {
        final java.util.List<String> list = new java.util.ArrayList<>();
        final XdStorageRuntimeException refusal = assertThrows(XdStorageRuntimeException.class,
                () -> io.github.xdstorage.observing.XdStorageObserverService.getObservableWrapper(list),
                "a container never wraps observably — the shape refuses loudly");
        final String message = String.valueOf(refusal.getMessage());
        assertTrue(message.contains("java.util.ArrayList"),
                "the refusal names the container class: " + message);
        assertTrue(message.contains("entity classes only"),
                "the refusal names the contract: " + message);
    }
}
