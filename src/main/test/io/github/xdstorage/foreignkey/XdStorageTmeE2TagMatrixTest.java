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
import io.github.xdstorage.XdStorageConfig;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * TMEFIX 82 E2 (docs/tasks/2.3.0/06): the isolation probe for the filed
 * «второе отношение» failure — a tag saved by the application, then attached to a
 * new task through the {@code @XdStorageAutoSave} collection, crashed the commit
 * («Index: -1» / «does not exists in index keys»). The model is the filed one MINUS
 * the search indexes (the isolation variant: Tag/Task/Project with the same double
 * declaration — the AutoSave tag collection + the parent reference on Task, the
 * plain task list on Project). The committed state of the matrix = the regression
 * net; the verdict is recorded in 06's disposition table.
 */
@DisplayName("TMEFIX 82 E2: the two-relation model without indexes — the attach-tag matrix")
public class XdStorageTmeE2TagMatrixTest {

    @TempDir
    Path tmp;

    private IXdFileStorage open(final String name) {
        return XdStorageProvider.newOrGetFileStorage("e2-" + name,
                tmp.resolve(name).toString(), 128, FilesFormat.YAML,
                XdStorageConfig.builder().daemonWorkerThreads(true).build());
    }

    private void shutdownQuietly(final IXdFileStorage storage) {
        try {
            storage.shutdown();
        } catch (final Throwable ignored) {
        }
    }

    private E2Tag tagNamed(final IXdFileStorage s, final String name) throws Exception {
        final IXdStorageTransaction tx = s.beginTransaction(60_000L);
        try {
            for (final E2Tag t : s.load(E2Tag.class, tx)) {
                if (name.equals(t.getName())) {
                    tx.rollback();
                    return t;
                }
            }
        } finally {
            tx.rollback();
        }
        return null;
    }

    @Test
    @DisplayName("T1: the explicit tag (own tx, reopen), attached to a new task")
    public void t1ExplicitTagReopenAttach() throws Exception {
        IXdFileStorage s = open("t1");
        IXdStorageTransaction tx = s.beginTransaction(60_000L);
        s.save(new E2Tag("t1"), tx);
        tx.commit();
        shutdownQuietly(s);

        s = open("t1");
        try {
            tx = s.beginTransaction(60_000L);
            final E2Task b = new E2Task("B");
            b.addTag(tagNamed(s, "t1"));
            s.save(b, tx);
            s.commitTransaction(tx);
        } finally {
            shutdownQuietly(s);
        }
    }

    @Test
    @DisplayName("T2: the same attach, NO reopen between")
    public void t2ExplicitTagNoReopenAttach() throws Exception {
        final IXdFileStorage s = open("t2");
        try {
            IXdStorageTransaction tx = s.beginTransaction(60_000L);
            s.save(new E2Tag("t1"), tx);
            tx.commit();

            tx = s.beginTransaction(60_000L);
            final E2Task b = new E2Task("B");
            b.addTag(tagNamed(s, "t1"));
            s.save(b, tx);
            s.commitTransaction(tx);
        } finally {
            shutdownQuietly(s);
        }
    }

    @Test
    @DisplayName("T3: the cascade tag (task A's collection), attached to a new task B after reopen")
    public void t3CascadeTagAttachAfterReopen() throws Exception {
        IXdFileStorage s = open("t3");
        IXdStorageTransaction tx = s.beginTransaction(60_000L);
        final E2Task a = new E2Task("A");
        a.addTag(new E2Tag("t1"));
        s.save(a, tx);
        s.commitTransaction(tx);
        shutdownQuietly(s);

        s = open("t3");
        try {
            tx = s.beginTransaction(60_000L);
            final E2Task b = new E2Task("B");
            b.addTag(tagNamed(s, "t1"));
            s.save(b, tx);
            s.commitTransaction(tx);
        } finally {
            shutdownQuietly(s);
        }
    }

    @Test
    @DisplayName("T4: the explicit tag; the task saved first, then the attach + update")
    public void t4SaveTaskThenAttachUpdate() throws Exception {
        final IXdFileStorage s = open("t4");
        try {
            IXdStorageTransaction tx = s.beginTransaction(60_000L);
            s.save(new E2Tag("t1"), tx);
            tx.commit();

            tx = s.beginTransaction(60_000L);
            final E2Task b = new E2Task("B");
            s.save(b, tx);
            b.addTag(tagNamed(s, "t1"));
            s.update(b, tx);
            s.commitTransaction(tx);
        } finally {
            shutdownQuietly(s);
        }
    }

    @Test
    @DisplayName("T6: the tag's update and the attach in the SAME tx")
    public void t6TagUpdateAndAttachSameTx() throws Exception {
        final IXdFileStorage s = open("t6");
        try {
            IXdStorageTransaction tx = s.beginTransaction(60_000L);
            s.save(new E2Tag("t1"), tx);
            tx.commit();

            tx = s.beginTransaction(60_000L);
            final E2Tag t1 = tagNamed(s, "t1");
            t1.setName("t1-updated");
            s.update(t1, tx);
            final E2Task b = new E2Task("B");
            b.addTag(t1);
            s.save(b, tx);
            s.commitTransaction(tx);
        } finally {
            shutdownQuietly(s);
        }
    }

    @Test
    @DisplayName("T7: the cascade tag; the new task attached IN A PROJECT (the parent reference)")
    public void t7AttachInProject() throws Exception {
        IXdFileStorage s = open(System.getProperty("e2.t7.folder", "t7"));
        IXdStorageTransaction tx = s.beginTransaction(60_000L);
        final E2Task a = new E2Task("A");
        a.addTag(new E2Tag("t1"));
        s.save(a, tx);
        s.save(new E2Project("P"), tx);
        s.commitTransaction(tx);
        shutdownQuietly(s);

        s = open(System.getProperty("e2.t7.folder", "t7"));
        try {
            tx = s.beginTransaction(60_000L);
            E2Project p = null;
            for (final E2Project loaded : s.load(E2Project.class, tx)) {
                if ("P".equals(loaded.getName())) {
                    p = loaded;
                }
            }
            assertNotNull(p, "the project survived the reopen");
            final E2Task b = new E2Task("B");
            b.addTag(tagNamed(s, "t1"));
            b.setParent(p);
            p.addTask(b);
            s.update(p, tx);
            s.commitTransaction(tx);
        } finally {
            shutdownQuietly(s);
        }
    }

    @Test
    @DisplayName("T8: a NEW tag and the existing tag both on a new task")
    public void t8NewAndExistingTags() throws Exception {
        IXdFileStorage s = open("t8");
        IXdStorageTransaction tx = s.beginTransaction(60_000L);
        s.save(new E2Tag("t1"), tx);
        tx.commit();
        shutdownQuietly(s);

        s = open("t8");
        try {
            tx = s.beginTransaction(60_000L);
            final E2Task b = new E2Task("B");
            b.addTag(new E2Tag("t2"));
            b.addTag(tagNamed(s, "t1"));
            s.save(b, tx);
            s.commitTransaction(tx);
        } finally {
            shutdownQuietly(s);
        }
    }

    @Test
    @DisplayName("T9 (the control): the tag saved AFTER the tasks in the same tx — the passing cell")
    public void t9TagSavedAfterTasksSameTx() throws Exception {
        final IXdFileStorage s = open("t9");
        try {
            IXdStorageTransaction tx = s.beginTransaction(60_000L);
            final E2Task b = new E2Task("B");
            b.addTag(new E2Tag("t1"));
            s.save(b, tx);
            s.commitTransaction(tx);
            shutdownQuietly(s);

            final IXdFileStorage v = open("t9");
            try {
                final IXdStorageTransaction vtx = v.beginTransaction(60_000L);
                final List<E2Tag> tags = new ArrayList<>();
                for (final E2Tag t : v.load(E2Tag.class, vtx)) {
                    tags.add(t);
                }
                vtx.rollback();
                assertEquals(1, tags.size(), "the cascade-created tag survived");
                assertEquals("t1", tags.get(0).getName());
            } finally {
                shutdownQuietly(v);
            }
        } finally {
            shutdownQuietly(s);
        }
    }
}
