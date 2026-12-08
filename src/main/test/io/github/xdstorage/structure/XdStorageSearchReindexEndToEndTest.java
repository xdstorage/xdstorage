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

package io.github.xdstorage.structure;

import io.github.xdstorage.IXdFileStorage;
import io.github.xdstorage.XdStorageProvider;
import io.github.xdstorage.serialization.FilesFormat;
import io.github.xdstorage.search.query.IXdStorageCriterionOperator;
import io.github.xdstorage.search.query.IXdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStoragePrimaryCriterion;
import io.github.xdstorage.search.query.XdStorageSearchQuery;
import io.github.xdstorage.structure.update.IXdStorageStructureUpdater;
import io.github.xdstorage.structure.update.XdStorageUpdateStructureResult;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.lang.reflect.Method;
import java.io.File;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SRCHREINDEX 74 (docs/tasks/2.2.0/74): the search re-index END-TO-END pin — the
 * guide's §9.2 recipe as a live scenario. The T-3a harness
 * ({@code XdStorageSchemaEvolutionTest}) pins the change-detection machinery for an
 * index that CHANGED ({@code {score}} → {@code {score, extra}}); this pin covers the
 * ADDED-index drift: entity v1 without any search index → save N records → the
 * baseline structure insert → entity v2 (the same FQCN + the index annotation) →
 * the pre-update finds answer empty (the added index has no tree yet) →
 * {@code executeStructureUpdate} reports the built-in search re-indexer → the
 * EQUALS / GTE / IN finds serve all N pre-existing records.
 *
 * <p>The pin exposed a FOUR-layer defect chain in the re-index machinery, all fixed
 * in the 74 round: (1) the ADDED-index drift registered no updater (the drift loop
 * compared only the OLD structure's indexes); (2) the update-first re-index primitive
 * threw "does not exists in index keys" for never-indexed records; (3) the walk hands
 * the UNMODIFIABLE wrapper whose generated class carries no index annotations — the
 * search calls silently no-oped against an empty index map; (4) the search-tree writes
 * staged into the migration's autonomous transaction did not survive its commit — the
 * re-index now runs in its OWN internal transaction (the 62-rebuild carrier). The
 * FIFTH layer — the reopen durability over a dual-classloader entity — is the BTreeId
 * Class-object identity vs the persisted-id round-trip, filed as
 * [2.3.0/03](../../tasks/2.3.0/03-btreeid-string-identity.md) with the @Disabled pin
 * below.</p>
 */
@DisplayName("SRCHREINDEX 74: the added search index — the drift, the re-index, the finds serve")
@SuppressWarnings({"unchecked", "rawtypes"})
public class XdStorageSearchReindexEndToEndTest {

    @TempDir
    Path tempDir;

    private static final String FQCN = "reindex74.e2e.ReindexEntity";

    /** The reopen scenario's OWN FQCN (the BUG-A discipline: the per-scenario package —
     * one shared FQCN across the tests = the static class-metadata registry returns the
     * FIRST test's loader Class for the name, poisoning every later scenario). */
    private static final String REOPEN_FQCN = "reindex74.reopen.ReindexEntity";
    private static final String REOPEN_V1_SOURCE = "package reindex74.reopen;\n"
            + "import io.github.xdstorage.XdStoragePolicy;\n"
            + "import io.github.xdstorage.annotations.XdStorageObjectId;\n"
            + "import io.github.xdstorage.annotations.XdStorageObjectPolicy;\n"
            + "@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)\n"
            + "public class ReindexEntity {\n"
            + "    @XdStorageObjectId\n"
            + "    private String id;\n"
            + "    private Long score;\n"
            + "    private String label;\n"
            + "    public String getId() { return id; }\n    public void setId(String id) { this.id = id; }\n"
            + "    public Long getScore() { return score; }\n    public void setScore(Long score) { this.score = "
            + "score; }\n"
            + "    public String getLabel() { return label; }\n    public void setLabel(String label) { this.label "
            + "= label; }\n"
            + "}\n";
    private static final String REOPEN_V2_SOURCE = REOPEN_V1_SOURCE
            .replace("import io.github.xdstorage.annotations.XdStorageObjectPolicy;\n",
                    "import io.github.xdstorage.annotations.XdStorageObjectPolicy;\n"
                            + "import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;\n")
            .replace("@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)\n",
                    "@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)\n"
                            + "@XdStorageObjectSearchIndex(indexName = \"reindex_idx\", indexFieldNames = "
                            + "{\"score\"}, t = 8)\n");

    private static final String V1_SOURCE = "package reindex74.e2e;\n"
            + "import io.github.xdstorage.XdStoragePolicy;\n"
            + "import io.github.xdstorage.annotations.XdStorageObjectId;\n"
            + "import io.github.xdstorage.annotations.XdStorageObjectPolicy;\n"
            + "@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)\n"
            + "public class ReindexEntity {\n"
            + "    @XdStorageObjectId\n"
            + "    private String id;\n"
            + "    private Long score;\n"
            + "    private String label;\n"
            + "    public String getId() { return id; }\n    public void setId(String id) { this.id = id; }\n"
            + "    public Long getScore() { return score; }\n    public void setScore(Long score) { this.score = "
            + "score; }\n"
            + "    public String getLabel() { return label; }\n    public void setLabel(String label) { this.label "
            + "= label; }\n"
            + "}\n";

    private static final String V2_SOURCE = V1_SOURCE
            .replace("import io.github.xdstorage.annotations.XdStorageObjectPolicy;\n",
                    "import io.github.xdstorage.annotations.XdStorageObjectPolicy;\n"
                            + "import io.github.xdstorage.annotations.XdStorageObjectSearchIndex;\n")
            .replace("@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)\n",
                    "@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)\n"
                            + "@XdStorageObjectSearchIndex(indexName = \"reindex_idx\", indexFieldNames = "
                            + "{\"score\"}, t = 8)\n");

    // --- the generated-class infrastructure (the T-3a port; each version in its own
    // class dir — the class-metadata registry is JVM-static, one shared generation
    // would pollute it) ---

    private static final class SourceObject extends SimpleJavaFileObject {
        private final String source;

        SourceObject(final String fqcn, final String source) {
            super(URI.create("string:///" + fqcn.replace('.', '/') + Kind.SOURCE.extension), Kind.SOURCE);
            this.source = source;
        }

        @Override
        public CharSequence getCharContent(final boolean ignoreEncodingErrors) {
            return source;
        }
    }

    private static Path compileVersion(final String version, final String fqcn, final String source) throws Exception {
        final Path out = Files.createDirectories(Paths.get("target", "reindex74-" + version + "-"
                + System.nanoTime()));
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "the test needs a JDK toolchain (system java compiler)");
        final DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(diagnostics, null, null)) {
            final boolean ok = compiler.getTask(null, fileManager, diagnostics,
                    Arrays.asList("-d", out.toString(), "-classpath", System.getProperty("java.class.path")),
                    null, Collections.singletonList(new SourceObject(fqcn, source))).call();
            assertTrue(ok, "generated " + version + " must compile: " + diagnostics.getDiagnostics());
        }
        return out;
    }

    private static Class<?> loadVersion(final Path classesDir, final String fqcn) throws Exception {
        return new URLClassLoader(new URL[]{classesDir.toUri().toURL()},
                XdStorageSearchReindexEndToEndTest.class.getClassLoader()).loadClass(fqcn);
    }

    private static Object newEntity(final Class<?> cl, final String id, final long score) throws Exception {
        final Object e = cl.getDeclaredConstructor().newInstance();
        set(e, "setId", id);
        set(e, "setScore", score);
        set(e, "setLabel", "label-" + id);
        return e;
    }

    private static void set(final Object o, final String setter, final Object value) throws Exception {
        for (final Method m : o.getClass().getMethods()) {
            if (m.getName().equals(setter) && m.getParameterCount() == 1) {
                final Class<?> p = m.getParameterTypes()[0];
                final Object converted = p == Long.TYPE || p == Long.class ? ((Number) value).longValue() : value;
                m.invoke(o, converted);
                return;
            }
        }
        throw new IllegalStateException("no public setter " + setter + " on " + o.getClass().getName());
    }

    private IXdFileStorage open(final String dirName) {
        return XdStorageProvider.newOrGetFileStorage("re74-" + dirName + "-" + System.nanoTime(),
                tempDir.resolve(dirName).toString(), 64, FilesFormat.YAML);
    }

    private List<IXdStorageStructureUpdater> executeUpdate(final IXdFileStorage storage, final Class<?> cl) throws
            Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60000L);
        try {
            final List<IXdStorageStructureUpdater> result = storage.executeStructureUpdate(cl);
            // ROLLBACK, not commit: the migration ran in the manager's own autonomous
            // transaction; the outer tx itself changed nothing (the T-3a lesson —
            // committing it journaled a null entry for the structure resource)
            storage.rollbackTransaction(tx);
            return result;
        } catch (final Exception e) {
            storage.rollbackTransaction(tx);
            throw e;
        }
    }

    private long countOf(final IXdFileStorage storage, final Class<?> cl,
                         final IXdStoragePrimaryCriterion criterion) throws Exception {
        final IXdStorageTransaction tx = storage.beginTransaction(60000L);
        try {
            return storage.count(cl, "reindex_idx", new XdStorageSearchQuery(criterion, null), tx);
        } finally {
            tx.rollback();
        }
    }

    private void assertFindsServeAllPreExisting(final IXdFileStorage storage, final Class<?> cl) throws Exception {
        assertEquals(1, countOf(storage, cl, new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.EQUALS, 200L)),
                "EQUALS: the pre-existing record serves through the re-built index");
        assertEquals(3, countOf(storage, cl, new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.GTE, 100L)),
                "GTE: all three pre-existing records serve");
        assertEquals(2, countOf(storage, cl, new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.IN, Arrays.asList(100L, 300L))),
                "IN: the membership serves through the re-built index");
    }

    @Test
    @DisplayName("the added index: the pre-update finds answer empty; the update reports the re-indexer; "
            + "the finds serve")
    public void indexAnnotationAddedDriftReIndexesAndServes() throws Exception {
        // === the v1 phase: the records exist with NO index; the baseline structure insert
        final Class<?> v1Class = loadVersion(compileVersion("v1", FQCN, V1_SOURCE), FQCN);
        IXdFileStorage storage = open("re74");
        final IXdStorageTransaction tx = storage.beginTransaction(60000L);
        for (final long score : new long[]{100L, 200L, 300L}) {
            storage.save(newEntity(v1Class, "r-" + score, score), tx);
        }
        storage.commitTransaction(tx);
        assertTrue(executeUpdate(storage, v1Class).isEmpty(), "the v1 structure baseline is inserted");
        storage.shutdown();

        // === the v2 phase: the same FQCN + the search index annotation
        final Class<?> v2Class = loadVersion(compileVersion("v2", FQCN, V2_SOURCE), FQCN);
        storage = open("re74");
        try {
            // THE DRIFT IS LOUD NOW (APPASKS A-2, docs/tasks/2.3.0/12): the added index has
            // no tree yet while the records exist — the count REFUSES with the tree-missing
            // message instead of the silent empty (the old concealment); nothing
            // auto-triggers the structure check — executeStructureUpdate is its only entry
            boolean loudBeforeUpdate = false;
            try {
                countOf(storage, v2Class, new XdStoragePrimaryCriterion(
                        IXdStorageCriterionOperator.EQUALS, 200L));
            } catch (final io.github.xdstorage.exceptions.XdStorageException loud) {
                loudBeforeUpdate = loud.getMessage().contains("search tree is missing");
            }
            assertTrue(loudBeforeUpdate,
                    "before the structure update the added index refuses loudly naming the missing tree");

            // the drift: the ADDED-index branch registers the built-in search re-indexer
            final List<IXdStorageStructureUpdater> executed = executeUpdate(storage, v2Class);
            assertEquals(1, executed.size(), "the added-index drift produces exactly one updater");
            assertTrue(executed.get(0).getUpdateName().contains("ReindexEntity-reindex_idx"),
                    "the updater is the built-in search re-indexer for the added index: "
                            + executed.get(0).getUpdateName());
            assertEquals(XdStorageUpdateStructureResult.SUCCESSFULLY, executed.get(0).getResult(),
                    "the re-indexer reports SUCCESS (a silent FAILURE would leave the index empty)");

            // the finds serve all N pre-existing records
            assertFindsServeAllPreExisting(storage, v2Class);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("BTREEID 2.3.0/03: the reopen serves the re-built index (the string identity)")
    public void reopenServesTheRebuiltIndex() throws Exception {
        // the identical seeding flow
        final Class<?> v1Class = loadVersion(compileVersion("reopen-v1", REOPEN_FQCN, REOPEN_V1_SOURCE), REOPEN_FQCN);
        IXdFileStorage storage = open("re74-reopen");
        final IXdStorageTransaction tx = storage.beginTransaction(60000L);
        for (final long score : new long[]{100L, 200L, 300L}) {
            storage.save(newEntity(v1Class, "r-" + score, score), tx);
        }
        storage.commitTransaction(tx);
        assertTrue(executeUpdate(storage, v1Class).isEmpty(), "the v1 structure baseline is inserted");
        storage.shutdown();

        final Class<?> v2Class = loadVersion(compileVersion("reopen-v2", REOPEN_FQCN, REOPEN_V2_SOURCE), REOPEN_FQCN);
        storage = open("re74-reopen");
        executeUpdate(storage, v2Class);
        assertFindsServeAllPreExisting(storage, v2Class);
        storage.shutdown();

        // THE REOPEN CELL — THE SAME FOLDER (the artifact found 2026-12/06: this cell used
        // to open a DIFFERENT ("re74-reopen2") folder — an empty storage — and the whole
        // "the reopen misses" premise was that artifact; the real reopen serves once the
        // folder is correct)
        storage = open("re74-reopen");
        try {
            assertFindsServeAllPreExisting(storage, v2Class);
        } finally {
            storage.shutdown();
        }
    }

    @Test
    @DisplayName("BTREEID: the cross-process reopen — a fresh JVM serves the finds and writes its own identity")
    public void crossProcessReopenServesThroughFreshJvm() throws Exception {
        // the writer = THIS JVM: the seed through the annotated entity (the same shape as
        // the isolated reopen scenario), the records persisted, the storage released
        final Class<?> writerClass = loadVersion(compileVersion("cp-v2", REOPEN_FQCN, REOPEN_V2_SOURCE),
                REOPEN_FQCN);
        final Path db = tempDir.resolve("cp");
        IXdFileStorage storage = open("cp");
        final IXdStorageTransaction tx = storage.beginTransaction(60_000L);
        for (final long score : new long[]{100L, 200L, 300L}) {
            final Object e = writerClass.getDeclaredConstructor().newInstance();
            final Method setId = writerClass.getMethod("setId", String.class);
            setId.invoke(e, "r-" + score);
            writerClass.getMethod("setScore", Long.class).invoke(e, score);
            storage.save(e, tx);
        }
        storage.commitTransaction(tx);
        storage.shutdown();

        // the reader = A FRESH JVM: the entity dir joins its classpath, the main class
        // runs the whole read + write cycle, the exit code carries the verdict
        final String javaHome = System.getProperty("java.home");
        final Path javaExe = Paths.get(javaHome, "bin", "java");
        final String classpath = System.getProperty("java.class.path") + File.pathSeparator
                + Paths.get("target", "reindex74-cp-v2-" + findCompileStamp("cp-v2"));
        final Process reader = new ProcessBuilder(javaExe.toString(), "-cp", classpath,
                XdStorageBtreeIdCrossProcessMain.class.getName(), db.toString(), REOPEN_FQCN)
                .redirectErrorStream(true)
                .start();
        final String output;
        try (java.util.Scanner scanner = new java.util.Scanner(reader.getInputStream(),
                java.nio.charset.StandardCharsets.UTF_8.name()).useDelimiter("\\A")) {
            output = scanner.hasNext() ? scanner.next() : "";
        }
        final int exit = reader.waitFor();
        assertTrue(exit == 0, "the fresh-JVM reader must exit 0; exit=" + exit + " output:\n" + output);
        assertTrue(output.contains("[CP] OK"), "the reader's OK marker; output:\n" + output);
    }

    /** The compile-version directories are timestamp-suffixed; resolves the one this
     * test just created (the latest matching the version tag). */
    private long findCompileStamp(final String versionTag) throws Exception {
        long latest = -1L;
        try (java.util.stream.Stream<Path> entries = java.nio.file.Files.list(Paths.get("target"))) {
            for (final java.util.Iterator<Path> it = entries.iterator(); it.hasNext(); ) {
                final String name = it.next().getFileName().toString();
                if (name.startsWith("reindex74-" + versionTag + "-")) {
                    final long stamp = Long.parseLong(name.substring(("reindex74-" + versionTag + "-").length()));
                    if (stamp > latest) {
                        latest = stamp;
                    }
                }
            }
        }
        if (latest < 0) {
            throw new IllegalStateException("the compiled entity dir for " + versionTag + " not found");
        }
        return latest;
    }
}
