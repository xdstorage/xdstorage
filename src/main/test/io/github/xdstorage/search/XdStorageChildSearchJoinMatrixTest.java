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

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.docs.ChildJoinBoard;
import io.github.xdstorage.docs.ChildJoinIssue;
import io.github.xdstorage.docs.ChildJoinProject;
import io.github.xdstorage.docs.ChildJoinStatus;
import io.github.xdstorage.docs.ChildJoinTask;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.search.query.IXdStorageChildCriterionOperator;
import io.github.xdstorage.search.query.XdStorageChildCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SRCHCHILD 75: THE CHILD-JOIN PROBE MATRIX — the pins for docs/SEARCH-GUIDE.md
 * § Searching through children. The cells (the task file's table is the authority):
 * <ol>
 *   <li>the JOIN semantics: ANY matched child answers the parent once (the dedup);
 *       no children / all non-matching = empty;</li>
 *   <li>the operators × types: CONTAINS is EXACT String equality on BOTH sides —
 *       an enum child field and a numeric child field never match (the today's-shape
 *       pins; the normalization fork = task 76); the String criterion with a
 *       numeric-typed value also never matches (no ladder on the child path);</li>
 *   <li>the id dance: the deferred ids (the confermer), the explicit ids, the mixed —
 *       live AND post-reopen;</li>
 *   <li>the maintenance: the child's field update moves the parent's answer; the
 *       parent's delete silences it;</li>
 *   <li>the policies: the embedded children ✓; the INDEPENDENT collection children ✓
 *       (the XdStorageClassIndexBuilder policy gate FIXED this round — the red-before
 *       cell); the AutoSave cascade join;</li>
 *   <li>the durability: the reopen; the torn parent tree → the 62 rebuild → the join
 *       serves again;</li>
 *   <li>the MVCC: the settled writes are exact (the rollback adds nothing, the commit
 *       joins) — the READ COMMITTED posture (4d1482e) applied to the child copies.</li>
 * </ol>
 * The entities live in io.github.xdstorage.docs (top-level REQUIRED: a nested parent
 * with a collection-typed child field breaks the wrapper codegen — the Outer$Inner
 * binary name leaks into the generated generic signature).
 */
@DisplayName("SRCHCHILD 75: матрица child-search join — семантика, типы, id-танец, ЖЦ, политики")
public class XdStorageChildSearchJoinMatrixTest {

    @TempDir
    Path folder;

    // ==== the helpers ====

    private ChildJoinTask task(final Long id, final String title, final ChildJoinStatus status,
                               final Long points) {
        final ChildJoinTask t = new ChildJoinTask();
        t.setId(id);
        t.setTitle(title);
        t.setStatus(status);
        t.setPoints(points);
        return t;
    }

    private IXdFileStorage openAt(final Path db, final String tag) {
        return XdStorageProvider.newOrGetFileStorage("childjoin-" + tag + "-" + System.nanoTime(),
                db.toString(), 64, FilesFormat.YAML);
    }

    private int joinProjectsByTaskTitle(final IXdFileStorage st, final String title) throws Exception {
        return joinProjects(st, new XdStorageChildCriterion("tasks", ChildJoinTask.class,
                "title", IXdStorageChildCriterionOperator.CONTAINS, title));
    }

    private int joinProjects(final IXdFileStorage st, final XdStorageChildCriterion crit) throws Exception {
        final IXdStorageTransaction tx = st.beginTransaction(60_000L);
        try {
            return st.load(ChildJoinProject.class, "proj_idx",
                    new XdStorageSearchQuery(null, crit), tx).size();
        } finally {
            tx.rollback();
        }
    }

    private int joinBoards(final IXdFileStorage st, final String label) throws Exception {
        final IXdStorageTransaction tx = st.beginTransaction(60_000L);
        try {
            return st.load(ChildJoinBoard.class, "board_idx",
                    new XdStorageSearchQuery(null, new XdStorageChildCriterion(
                            "issues", ChildJoinIssue.class, "label",
                            IXdStorageChildCriterionOperator.CONTAINS, label)), tx).size();
        } finally {
            tx.rollback();
        }
    }

    private IXdFileStorage seededProject(final Path db) throws Exception {
        final IXdFileStorage storage = openAt(db, "seed");
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final ChildJoinProject p1 = new ChildJoinProject();
        p1.setId(1L);
        p1.setName("alpha-project");
        p1.addTask(task(10L, "alpha", ChildJoinStatus.OPEN, 10L));
        p1.addTask(task(11L, "alpha", ChildJoinStatus.CLOSED, 20L));
        p1.addTask(task(12L, "beta", ChildJoinStatus.OPEN, 30L));
        storage.save(p1, tx);
        final ChildJoinProject p2 = new ChildJoinProject();
        p2.setId(2L);
        p2.setName("quiet-project");
        p2.addTask(task(20L, "gamma", ChildJoinStatus.OPEN, 40L));
        storage.save(p2, tx);
        storage.commitTransaction(tx);
        return storage;
    }

    // ==== (a) the JOIN semantics ====

    @Test
    @DisplayName("JOIN: ANY matched child answers the parent ONCE — no duplicates, no all-match requirement")
    public void joinAnyChildAnswersOnce() throws Exception {
        final IXdFileStorage storage = seededProject(folder.resolve("join"));
        try {
            assertEquals(1, joinProjectsByTaskTitle(storage, "alpha"),
                    "two children match \"alpha\" — the parent answers once");
            assertEquals(1, joinProjectsByTaskTitle(storage, "beta"),
                    "one child matches — the parent answers");
            assertEquals(1, joinProjectsByTaskTitle(storage, "gamma"),
                    "the other parent's child answers its own parent");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("JOIN: no children / all non-matching = empty")
    public void joinNoMatchEmpty() throws Exception {
        final IXdFileStorage storage = seededProject(folder.resolve("nomatch"));
        try {
            // a childless parent joins the index like any other — it never answers
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final ChildJoinProject lonely = new ChildJoinProject();
            lonely.setId(3L);
            lonely.setName("childless");
            storage.save(lonely, tx);
            storage.commitTransaction(tx);

            assertEquals(0, joinProjectsByTaskTitle(storage, "nonexistent"),
                    "no child matches — the empty answer");

            final IXdStorageTransaction tx2 = storage.beginTransaction(60_000L);
            final List<ChildJoinProject> gamma = new java.util.ArrayList<>(storage.load(
                    ChildJoinProject.class, "proj_idx", new XdStorageSearchQuery(null,
                            new XdStorageChildCriterion("tasks", ChildJoinTask.class, "title",
                                    IXdStorageChildCriterionOperator.CONTAINS, "gamma")), tx2));
            tx2.rollback();
            assertEquals(1, gamma.size());
            assertEquals("quiet-project", gamma.get(0).getName(),
                    "the childless parent never answers the join");
        } finally {
            storage.shutdown();
        }
    }

    // ==== (b) the operators × types through the child ====

    @Test
    @DisplayName("CHILDGAPS 76: an enum child field answers BOTH forms (the ladder on the child path)")
    public void childEnumCriterionAnswersBothForms() throws Exception {
        final IXdFileStorage storage = seededProject(folder.resolve("types"));
        try {
            // the enum child field: BOTH forms match now (the task-70 ladder mirrored
            // into the child compare — the constant and its name-string are the same
            // key through the name fallback; the stored copy's YAML round-trip makes
            // the string form the reopen shape). The statuses in the seed: p1 has
            // OPEN/CLOSED tasks, p2 has an OPEN task.
            assertEquals(2, joinProjects(storage, new XdStorageChildCriterion("tasks",
                    ChildJoinTask.class, "status", IXdStorageChildCriterionOperator.EQUALS,
                    ChildJoinStatus.OPEN)), "the enum-constant form: both projects with OPEN tasks");
            assertEquals(2, joinProjects(storage, new XdStorageChildCriterion("tasks",
                    ChildJoinTask.class, "status", IXdStorageChildCriterionOperator.EQUALS,
                    "OPEN")), "the name-string form: the same records");
            assertEquals(1, joinProjects(storage, new XdStorageChildCriterion("tasks",
                    ChildJoinTask.class, "status", IXdStorageChildCriterionOperator.EQUALS,
                    ChildJoinStatus.CLOSED)), "the enum-constant form: only p1 has CLOSED");
            assertEquals(1, joinProjects(storage, new XdStorageChildCriterion("tasks",
                    ChildJoinTask.class, "status", IXdStorageChildCriterionOperator.EQUALS,
                    "CLOSED")), "the name-string form: the same record");
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("CHILDGAPS 76: a numeric child field answers; a numeric-typed value coerces on a String field")
    public void numericChildFieldAnswersAndCoerces() throws Exception {
        final IXdFileStorage storage = seededProject(folder.resolve("numvalue"));
        try {
            // the numeric child field (points, Long): the Long criterion matches
            // numerically (p1 carries the 10-point task; p2 does not)
            assertEquals(1, joinProjects(storage, new XdStorageChildCriterion("tasks",
                            ChildJoinTask.class, "points", IXdStorageChildCriterionOperator.EQUALS, 10L)),
                    "the Long criterion matches the Long copies numerically");
            // a numeric-typed criterion on a String child field: the numeric pair
            // coerces when the string is numeric-looking ("250" vs 250L)
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final ChildJoinProject numeric = new ChildJoinProject();
            numeric.setId(3L);
            numeric.setName("numeric-project");
            numeric.addTask(task(30L, "250", ChildJoinStatus.OPEN, 50L));
            storage.save(numeric, tx);
            storage.commitTransaction(tx);
            assertEquals(1, joinProjects(storage, new XdStorageChildCriterion("tasks",
                            ChildJoinTask.class, "title", IXdStorageChildCriterionOperator.EQUALS, 250L)),
                    "a Long criterion value coerces against the numeric-looking String copy");
            assertEquals(0, joinProjects(storage, new XdStorageChildCriterion("tasks",
                            ChildJoinTask.class, "title", IXdStorageChildCriterionOperator.EQUALS, 10L)),
                    "a Long criterion still misses the word copies (alpha/beta/gamma)");
        } finally {
            storage.shutdown();
        }
    }

    // ==== (c) the id dance ====

    @Test
    @DisplayName("the id dance: the deferred ids, the explicit ids, the mixed — live and post-reopen")
    public void idDanceLiveAndPostReopen() throws Exception {
        final Path db = folder.resolve("dance");
        IXdFileStorage storage = openAt(db, "dance-w");
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        // the deferred children (the auto ids assigned at the commit — the confermer path)
        final ChildJoinProject deferred = new ChildJoinProject();
        deferred.setName("deferred");
        deferred.addTask(task(null, "dance-deferred", ChildJoinStatus.OPEN, 1L));
        deferred.addTask(task(null, "dance-deferred", ChildJoinStatus.CLOSED, 2L));
        storage.save(deferred, tx);
        // the explicit ids
        final ChildJoinProject explicit = new ChildJoinProject();
        explicit.setId(50L);
        explicit.setName("explicit");
        explicit.addTask(task(500L, "dance-explicit", ChildJoinStatus.OPEN, 3L));
        storage.save(explicit, tx);
        // the mixed: one identified child, one deferred
        final ChildJoinProject mixed = new ChildJoinProject();
        mixed.setId(51L);
        mixed.setName("mixed");
        mixed.addTask(task(510L, "dance-mixed", ChildJoinStatus.OPEN, 4L));
        mixed.addTask(task(null, "dance-mixed", ChildJoinStatus.CLOSED, 5L));
        storage.save(mixed, tx);
        storage.commitTransaction(tx);

        assertEquals(1, joinProjectsByTaskTitle(storage, "dance-deferred"), "the deferred ids confer");
        assertEquals(1, joinProjectsByTaskTitle(storage, "dance-explicit"), "the explicit ids serve");
        assertEquals(1, joinProjectsByTaskTitle(storage, "dance-mixed"), "the mixed pair confers");
        storage.shutdown();

        storage = openAt(db, "dance-r");
        assertEquals(1, joinProjectsByTaskTitle(storage, "dance-deferred"), "the deferred: durable");
        assertEquals(1, joinProjectsByTaskTitle(storage, "dance-explicit"), "the explicit: durable");
        assertEquals(1, joinProjectsByTaskTitle(storage, "dance-mixed"), "the mixed: durable");
        storage.shutdown();
    }

    // ==== (d) the maintenance ====

    @Test
    @DisplayName("the child's field update moves the parent's answer; the parent's delete silences it")
    public void maintenanceMovesAndSilences() throws Exception {
        final IXdFileStorage storage = seededProject(folder.resolve("maint"));
        try {
            // the embedded children move with the parent's update (the child's field
            // changes ride the parent's save)
            final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
            final ChildJoinProject p1 = storage.load(ChildJoinProject.class, 1L, tx);
            p1.getTasks().get(0).setTitle("renamed");
            storage.update(p1, tx);
            storage.commitTransaction(tx);

            assertEquals(1, joinProjectsByTaskTitle(storage, "renamed"), "the new value serves");
            assertEquals(1, joinProjectsByTaskTitle(storage, "alpha"),
                    "the second alpha child keeps the old value answerable");

            // the parent's delete removes the record (the embedded children die with it)
            final IXdStorageTransaction dtx = storage.beginTransaction(60_000L);
            final ChildJoinProject doomed = storage.load(ChildJoinProject.class, 1L, dtx);
            storage.delete(doomed, dtx);
            storage.commitTransaction(dtx);
            assertEquals(0, joinProjectsByTaskTitle(storage, "renamed"), "the deleted parent is silent");
        } finally {
            storage.shutdown();
        }
    }

    // ==== (e) the policies ====

    @Test
    @DisplayName("the INDEPENDENT collection children join too (the policy gate fixed; the red-before cell)")
    public void independentCollectionChildrenJoin() throws Exception {
        final Path db = folder.resolve("indep");
        IXdFileStorage storage = openAt(db, "indep-w");
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final ChildJoinBoard b = new ChildJoinBoard();
        b.setId(1L);
        b.setName("main-board");
        final ChildJoinIssue i1 = new ChildJoinIssue();
        i1.setId(100L);
        i1.setLabel("first-label");
        b.getIssues().add(i1);
        storage.save(b, tx);
        storage.commitTransaction(tx);

        assertEquals(1, joinBoards(storage, "first-label"),
                "the independent children's flattened copy lands (the policy gate fixed this round)");
        storage.shutdown();
    }

    @Test
    @DisplayName("CHILDPROP 77 red-before: the child-alone update moves the parent's answer")
    public void childAloneUpdateMovesTheParentAnswer() throws Exception {
        final Path db = folder.resolve("prop");
        IXdFileStorage storage = openAt(db, "prop-w");
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final ChildJoinBoard b = new ChildJoinBoard();
        b.setId(1L);
        b.setName("prop-board");
        final ChildJoinIssue i1 = new ChildJoinIssue();
        i1.setId(100L);
        i1.setLabel("before-label");
        b.getIssues().add(i1);
        storage.save(b, tx);
        storage.commitTransaction(tx);

        final IXdStorageTransaction utx = storage.beginTransaction(60_000L);
        final ChildJoinIssue loaded = storage.load(ChildJoinIssue.class, 100L, utx);
        loaded.setLabel("after-label");
        storage.update(loaded, utx);
        storage.commitTransaction(utx);

        assertEquals(0, joinBoards(storage, "before-label"), "the old value stops answering");
        assertEquals(1, joinBoards(storage, "after-label"), "the new value answers");
        storage.shutdown();
    }

    @Test
    @DisplayName("CHILDPROP 77 red-before: the parent's own update keeps the children's copies")
    public void parentUpdateKeepsTheChildCopies() throws Exception {
        final Path db = folder.resolve("prop-parent");
        IXdFileStorage storage = openAt(db, "prop-parent-w");
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final ChildJoinBoard b = new ChildJoinBoard();
        b.setId(1L);
        b.setName("prop-parent-board");
        final ChildJoinIssue i1 = new ChildJoinIssue();
        i1.setId(100L);
        i1.setLabel("kept-label");
        b.getIssues().add(i1);
        storage.save(b, tx);
        storage.commitTransaction(tx);
        assertEquals(1, joinBoards(storage, "kept-label"), "the save indexed the copy");

        // the parent's own re-save: the load materializes the children as the id-only
        // REFERENCE STUBS (the null fields — the observed drop shape), the update
        // rebuilds the record through them — the copy must survive the rebuild
        final IXdStorageTransaction utx = storage.beginTransaction(60_000L);
        final ChildJoinBoard loaded = storage.load(ChildJoinBoard.class, 1L, utx);
        storage.update(loaded, utx);
        storage.commitTransaction(utx);

        assertEquals(1, joinBoards(storage, "kept-label"), "the parent's own update keeps the copy");
        storage.shutdown();
    }

    @Test
    @DisplayName("CHILDPROP 77 residual: the child-alone delete of a referenced child refuses at commit (the FK veto)")
    public void childAloneDeleteRefusedByForeignKeyVeto() throws Exception {
        final Path db = folder.resolve("prop-del");
        IXdFileStorage storage = openAt(db, "prop-del-w");
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final ChildJoinBoard b = new ChildJoinBoard();
        b.setId(1L);
        b.setName("prop-del-board");
        final ChildJoinIssue i1 = new ChildJoinIssue();
        i1.setId(100L);
        i1.setLabel("deleted-label");
        b.getIssues().add(i1);
        storage.save(b, tx);
        storage.commitTransaction(tx);
        assertEquals(1, joinBoards(storage, "deleted-label"), "the save indexed the copy");

        // the child-alone delete never goes through: the commit-time FK check vetoes
        // the delete of a still-referenced child ("Not all foreign keys are deleted
        // for relation ...") — the parent's copy can never go stale through a
        // COMMITTED child delete; the removal rides the parent's update (the AutoSave
        // diff dissolves the pair and the rebuilt record drops the child part — the
        // 77 stub resolution keeps that rebuild honest)
        final IXdStorageTransaction dtx = storage.beginTransaction(60_000L);
        final ChildJoinIssue loaded = storage.load(ChildJoinIssue.class, 100L, dtx);
        storage.delete(loaded, dtx);
        org.junit.jupiter.api.Assertions.assertThrows(
                io.github.xdstorage.exceptions.XdStorageRuntimeException.class,
                () -> storage.commitTransaction(dtx),
                "the child-alone delete of a referenced child: the FK veto at commit");
        dtx.rollback();

        assertEquals(1, joinBoards(storage, "deleted-label"),
                "the vetoed delete left the join intact (the tx rolled back)");
        storage.shutdown();
    }

    @Test
    @DisplayName("the AutoSave cascade join: the parent's save indexes the cascaded children")
    public void autoSaveCascadeJoin() throws Exception {
        final Path db = folder.resolve("cascade");
        IXdFileStorage storage = openAt(db, "cascade-w");
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        final ChildJoinBoard b = new ChildJoinBoard();
        b.setId(1L);
        b.setName("cascade-board");
        final ChildJoinIssue i1 = new ChildJoinIssue();
        i1.setLabel("cascade-label");
        b.getIssues().add(i1);
        storage.save(b, tx);
        storage.commitTransaction(tx);
        final IXdStorageTransaction check = storage.beginTransaction(60_000L);
        assertTrue(b.getIssues().get(0).getId() != null, "the cascade assigned the child id");
        check.rollback();

        assertEquals(1, joinBoards(storage, "cascade-label"),
                "the cascaded children's copy lands (the deferred ids confer)");
        storage.shutdown();
    }

    // ==== (f) the durability ====

    @Test
    @DisplayName("the reopen serves the join; the torn parent tree rebuilds (62) and the join serves again")
    public void reopenAndTornRebuildServeTheJoin() throws Exception {
        final Path db = folder.resolve("dur");
        IXdFileStorage storage = seededProject(db);
        storage.shutdown();

        storage = openAt(db, "dur-r");
        assertEquals(1, joinProjectsByTaskTitle(storage, "alpha"), "the join serves after the reopen");
        storage.shutdown();

        // tear the parent's search tree header (the crash shape)
        final Path header = db.resolve("indexes").resolve("XdStorageBTree")
                .resolve("XdStorageBTree-ChildJoinProject-proj_idx.yaml");
        assertTrue(Files.exists(header), "the search tree header exists");
        final byte[] all = Files.readAllBytes(header);
        Files.write(header, Arrays.copyOf(all, all.length / 3));

        storage = openAt(db, "dur-t");
        assertEquals(1, joinProjectsByTaskTitle(storage, "alpha"),
                "the first find rebuilds the torn tree and the join serves again");
        storage.shutdown();
    }

    // ==== (g) the MVCC posture ====

    @Test
    @DisplayName("MVCC through the join: the settled writes are exact")
    public void mvccSettledWritesExact() throws Exception {
        final IXdFileStorage storage = seededProject(folder.resolve("mvcc"));
        try {
            // the staged child save → rollback: nothing joins
            final IXdStorageTransaction staged = storage.beginTransaction(60_000L);
            final ChildJoinProject p3 = new ChildJoinProject();
            p3.setId(3L);
            p3.setName("staged-project");
            p3.addTask(task(30L, "staged-title", ChildJoinStatus.OPEN, 1L));
            storage.save(p3, staged);
            staged.rollback();
            assertEquals(0, joinProjectsByTaskTitle(storage, "staged-title"),
                    "the rolled-back parent (and its children) never join");

            // the committed join answers
            final IXdStorageTransaction committed = storage.beginTransaction(60_000L);
            final ChildJoinProject p4 = new ChildJoinProject();
            p4.setId(4L);
            p4.setName("committed-project");
            p4.addTask(task(40L, "committed-title", ChildJoinStatus.OPEN, 1L));
            storage.save(p4, committed);
            storage.commitTransaction(committed);
            assertEquals(1, joinProjectsByTaskTitle(storage, "committed-title"),
                    "the committed parent joins");
        } finally {
            storage.shutdown();
        }
    }

    // ==== the loudness guard ====

    @Test
    @DisplayName("CHILDGAPS 76: an unknown child field name / class / field refuses loudly at the query entry")
    public void unknownChildFieldNameRefusesLoudly() throws Exception {
        final IXdFileStorage storage = seededProject(folder.resolve("unknown"));
        try {
            // the annotation contract says both names "must exist" — now the engine
            // enforces it at the query entries (the mirror of the unknown-indexName
            // refusal): the undeclared child field name, the undeclared child class
            // and the undeclared child criterion field each refuse loudly, naming
            // the offending part (the silent empty was the trap class).
            org.junit.jupiter.api.Assertions.assertThrows(
                    io.github.xdstorage.exceptions.XdStorageException.class,
                    () -> joinProjects(storage, new XdStorageChildCriterion("nonexistent",
                            ChildJoinTask.class, "title", IXdStorageChildCriterionOperator.EQUALS, "x")),
                    "the unknown child field name: the loud refusal naming the field");
            org.junit.jupiter.api.Assertions.assertThrows(
                    io.github.xdstorage.exceptions.XdStorageException.class,
                    () -> joinProjects(storage, new XdStorageChildCriterion("tasks",
                            ChildJoinIssue.class, "label", IXdStorageChildCriterionOperator.EQUALS, "x")),
                    "the undeclared child class on this index: the loud refusal");
            org.junit.jupiter.api.Assertions.assertThrows(
                    io.github.xdstorage.exceptions.XdStorageException.class,
                    () -> joinProjects(storage, new XdStorageChildCriterion("tasks",
                            ChildJoinTask.class, "nonexistentField", IXdStorageChildCriterionOperator.EQUALS, "x")),
                    "the undeclared child criterion field: the loud refusal");
        } finally {
            storage.shutdown();
        }
    }
}
